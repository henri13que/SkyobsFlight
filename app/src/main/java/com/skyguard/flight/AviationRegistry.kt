package com.skyguard.flight

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Внутренний справочник аэропортов и авиакомпаний.
 * Обеспечивает мгновенный локальный поиск, подстановку названий,
 * координат для карты (если API их не прислал) и подсказки в поиске/расписании.
 */
data class AirportEntry(
    val iata: String,
    val icao: String,
    val nameRu: String,
    val nameEn: String,
    val cityRu: String,
    val cityEn: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    val searchKeywords: List<String> = emptyList(),
    val runwaysCount: Int? = null,
    val elevationMeters: Int? = null,
    val timeZoneId: String? = null,
    val ident: String? = null,
) {
    val lookupCode: String get() = iata.ifBlank { icao }
    val identityLabel: String get() = lookupCode.ifBlank { ident.orEmpty() }
    val registryKey: String get() = when {
        icao.isNotBlank() -> "ICAO:$icao"
        iata.isNotBlank() -> "IATA:$iata"
        else -> "IDENT:${ident.orEmpty()}"
    }
}

data class AirlineEntry(
    val iata: String,
    val icao: String,
    val nameRu: String,
    val nameEn: String,
    val callsignPrefix: String? = null,
    val aliases: List<String> = emptyList(),
)

object AviationRegistry {

    private val extraRussianAirportLabels = mapOf(
        "EGKK" to ("Аэропорт Гатвик" to "Лондон"),
        "EGGW" to ("Аэропорт Лутон" to "Лондон"),
        "EGSS" to ("Аэропорт Станстед" to "Лондон"),
        "EGLC" to ("Аэропорт Лондон-Сити" to "Лондон"),
        "LFPG" to ("Аэропорт имени Шарля де Голля" to "Париж"),
        "LFPO" to ("Аэропорт Орли" to "Париж"),
        "EHAM" to ("Аэропорт Схипхол" to "Амстердам"),
        "EDDF" to ("Аэропорт Франкфурта-на-Майне" to "Франкфурт-на-Майне"),
        "EDDM" to ("Аэропорт Мюнхена" to "Мюнхен"),
        "LOWW" to ("Международный аэропорт Вены" to "Вена"),
        "LHBP" to ("Аэропорт имени Ференца Листа" to "Будапешт"),
        "LDZA" to ("Аэропорт имени Франьо Туджмана" to "Загреб"),
        "LYBE" to ("Аэропорт имени Николы Теслы" to "Белград"),
        "LYTV" to ("Аэропорт Тиват" to "Тиват"),
        "LATI" to ("Аэропорт имени Матери Терезы" to "Тирана"),
        "LBSF" to ("Аэропорт Софии" to "София"),
        "LROP" to ("Аэропорт имени Анри Коанды" to "Бухарест"),
        "LEMD" to ("Аэропорт имени Адольфо Суареса, Мадрид-Барахас" to "Мадрид"),
        "LEBL" to ("Аэропорт имени Жозепа Таррадельяса, Барселона — Эль-Прат" to "Барселона"),
    )

    private val extraRussianAirportByIata = mapOf(
        // Европа
        "LHR" to ("Хитроу" to "Лондон"),
        "LGW" to ("Гатвик" to "Лондон"),
        "STN" to ("Станстед" to "Лондон"),
        "LTN" to ("Лутон" to "Лондон"),
        "LCY" to ("Лондон-Сити" to "Лондон"),
        "MAN" to ("Манчестер" to "Манчестер"),
        "EDI" to ("Эдинбург" to "Эдинбург"),
        "DUB" to ("Дублин" to "Дублин"),
        "CDG" to ("Шарль-де-Голль" to "Париж"),
        "ORY" to ("Орли" to "Париж"),
        "NCE" to ("Кот-д’Азур" to "Ницца"),
        "LYS" to ("Сент-Экзюпери" to "Лион"),
        "MRS" to ("Прованс" to "Марсель"),
        "AMS" to ("Схипхол" to "Амстердам"),
        "BRU" to ("Брюссель" to "Брюссель"),
        "FRA" to ("Франкфурт" to "Франкфурт"),
        "MUC" to ("Мюнхен" to "Мюнхен"),
        "BER" to ("Бранденбург" to "Берлин"),
        "DUS" to ("Дюссельдорф" to "Дюссельдорф"),
        "HAM" to ("Гамбург" to "Гамбург"),
        "CGN" to ("Кёльн/Бонн" to "Кёльн"),
        "ZRH" to ("Цюрих" to "Цюрих"),
        "GVA" to ("Женева" to "Женева"),
        "VIE" to ("Швехат" to "Вена"),
        "PRG" to ("Вацлав Гавел" to "Прага"),
        "BUD" to ("Ференц Лист" to "Будапешт"),
        "WAW" to ("Шопен" to "Варшава"),
        "KRK" to ("Краков" to "Краков"),
        "GDN" to ("Гданьск" to "Гданьск"),
        "OTP" to ("Отопени" to "Бухарест"),
        "SOF" to ("София" to "София"),
        "ATH" to ("Элефтериос Венизелос" to "Афины"),
        "SKG" to ("Македония" to "Салоники"),
        "FCO" to ("Фьюмичино" to "Рим"),
        "MXP" to ("Мальпенса" to "Милан"),
        "LIN" to ("Линате" to "Милан"),
        "BGY" to ("Бергамо" to "Милан"),
        "VCE" to ("Марко Поло" to "Венеция"),
        "NAP" to ("Неаполь" to "Неаполь"),
        "BLQ" to ("Болонья" to "Болонья"),
        "MAD" to ("Барахас" to "Мадрид"),
        "BCN" to ("Эль-Прат" to "Барселона"),
        "AGP" to ("Малага" to "Малага"),
        "ALC" to ("Аликанте" to "Аликанте"),
        "PMI" to ("Пальма-де-Майорка" to "Пальма"),
        "VLC" to ("Валенсия" to "Валенсия"),
        "TFS" to ("Тенерифе Южный" to "Тенерифе"),
        "LIS" to ("Лиссабон" to "Лиссабон"),
        "OPO" to ("Порту" to "Порту"),
        "CPH" to ("Каструп" to "Копенгаген"),
        "ARN" to ("Арланда" to "Стокгольм"),
        "OSL" to ("Гардермуэн" to "Осло"),
        "HEL" to ("Вантаа" to "Хельсинки"),
        "KEF" to ("Кеблавик" to "Рейкьявик"),
        "LCA" to ("Ларнака" to "Ларнака"),
        "PFO" to ("Пафос" to "Пафос"),
        "MLA" to ("Мальта" to "Мальта"),
        "ZAG" to ("Загреб" to "Загреб"),
        "LJU" to ("Любляна" to "Любляна"),
        "SPU" to ("Сплит" to "Сплит"),
        "DBV" to ("Дубровник" to "Дубровник"),
        "TIV" to ("Тиват" to "Тиват"),
        "TIA" to ("Тирана" to "Тирана"),
        "SKP" to ("Скопье" to "Скопье"),
        "SJJ" to ("Сараево" to "Сараево"),
        "RIX" to ("Рига" to "Рига"),
        "VNO" to ("Вильнюс" to "Вильнюс"),
        "TLL" to ("Таллин" to "Таллин"),
        "ESB" to ("Эсенбога" to "Анкара"),
        "ADB" to ("Аднан Мендерес" to "Измир"),
        // Северная и Центральная Америка
        "JFK" to ("Джон Кеннеди" to "Нью-Йорк"),
        "EWR" to ("Ньюарк" to "Нью-Йорк"),
        "LGA" to ("Ла-Гуардия" to "Нью-Йорк"),
        "BOS" to ("Логан" to "Бостон"),
        "IAD" to ("Даллес" to "Вашингтон"),
        "DCA" to ("Рейган" to "Вашингтон"),
        "PHL" to ("Филадельфия" to "Филадельфия"),
        "MIA" to ("Майами" to "Майами"),
        "FLL" to ("Форт-Лодердейл" to "Форт-Лодердейл"),
        "MCO" to ("Орландо" to "Орландо"),
        "ATL" to ("Хартсфилд-Джексон" to "Атланта"),
        "ORD" to ("О’Хара" to "Чикаго"),
        "MDW" to ("Мидуэй" to "Чикаго"),
        "DFW" to ("Даллас/Форт-Уэрт" to "Даллас"),
        "IAH" to ("Джордж Буш" to "Хьюстон"),
        "DEN" to ("Денвер" to "Денвер"),
        "LAX" to ("Лос-Анджелес" to "Лос-Анджелес"),
        "SFO" to ("Сан-Франциско" to "Сан-Франциско"),
        "SAN" to ("Сан-Диего" to "Сан-Диего"),
        "LAS" to ("Гарри Рид" to "Лас-Вегас"),
        "SEA" to ("Сиэтл/Такома" to "Сиэтл"),
        "PHX" to ("Скай-Харбор" to "Финикс"),
        "PDX" to ("Портленд" to "Портленд"),
        "SLC" to ("Солт-Лейк-Сити" to "Солт-Лейк-Сити"),
        "AUS" to ("Остин-Бергстром" to "Остин"),
        "BNA" to ("Нашвилл" to "Нашвилл"),
        "RDU" to ("Роли-Дарем" to "Роли"),
        "ANC" to ("Тед Стивенс" to "Анкоридж"),
        "HNL" to ("Дэниел Иноуэ" to "Гонолулу"),
        "OGG" to ("Кахулуи" to "Мауи"),
        "KOA" to ("Кона" to "Кона"),
        "LIH" to ("Лихуэ" to "Лихуэ"),
        "MSP" to ("Миннеаполис/Сент-Пол" to "Миннеаполис"),
        "DTW" to ("Детройт" to "Детройт"),
        "CLT" to ("Шарлотт" to "Шарлотт"),
        "YYZ" to ("Пирсон" to "Торонто"),
        "YVR" to ("Ванкувер" to "Ванкувер"),
        "YUL" to ("Трюдо" to "Монреаль"),
        "MEX" to ("Бенито Хуарес" to "Мехико"),
        "CUN" to ("Канкун" to "Канкун"),
        "HAV" to ("Хосе Марти" to "Гавана"),
        "PUJ" to ("Пунта-Кана" to "Пунта-Кана"),
        "PTY" to ("Токумен" to "Панама"),
        // Ближний Восток и Африка
        "TLV" to ("Бен-Гурион" to "Тель-Авив"),
        "AMM" to ("Королева Алия" to "Амман"),
        "RUH" to ("Король Халид" to "Эр-Рияд"),
        "JED" to ("Король Абдул-Азиз" to "Джидда"),
        "DMM" to ("Король Фахд" to "Даммам"),
        "BAH" to ("Бахрейн" to "Бахрейн"),
        "KWI" to ("Кувейт" to "Кувейт"),
        "MCT" to ("Маскат" to "Маскат"),
        "CMN" to ("Мухаммед V" to "Касабланка"),
        "RAK" to ("Менара" to "Марракеш"),
        "TUN" to ("Тунис-Карфаген" to "Тунис"),
        "ADD" to ("Боле" to "Аддис-Абеба"),
        "NBO" to ("Джомо Кениата" to "Найроби"),
        "CPT" to ("Кейптаун" to "Кейптаун"),
        "JNB" to ("О. Р. Тамбо" to "Йоханнесбург"),
        "MRU" to ("Сивусагур Рамгулам" to "Маврикий"),
        "SEZ" to ("Маэ" to "Сейшелы"),
        "ZNZ" to ("Абейд Амани Каруме" to "Занзибар"),
        // Азия и Тихоокеанский регион
        "SIN" to ("Чанги" to "Сингапур"),
        "KUL" to ("Куала-Лумпур" to "Куала-Лумпур"),
        "HKG" to ("Гонконг" to "Гонконг"),
        "MFM" to ("Макао" to "Макао"),
        "TPE" to ("Таоюань" to "Тайбэй"),
        "ICN" to ("Инчхон" to "Сеул"),
        "GMP" to ("Кимпхо" to "Сеул"),
        "NRT" to ("Нарита" to "Токио"),
        "HND" to ("Ханэда" to "Токио"),
        "KIX" to ("Кансай" to "Осака"),
        "CTS" to ("Нью-Титосэ" to "Саппоро"),
        "FUK" to ("Фукуока" to "Фукуока"),
        "SGN" to ("Таншоннят" to "Хошимин"),
        "HAN" to ("Нойбай" to "Ханой"),
        "DAD" to ("Дананг" to "Дананг"),
        "CXR" to ("Камрань" to "Нячанг"),
        "MNL" to ("Ниной Акино" to "Манила"),
        "CGK" to ("Сукарно-Хатта" to "Джакарта"),
        "DPS" to ("Нгурах-Рай" to "Бали"),
        "BOM" to ("Чатрапати Шиваджи" to "Мумбаи"),
        "BLR" to ("Кемпегоуда" to "Бангалор"),
        "MAA" to ("Ченнаи" to "Ченнаи"),
        "CCU" to ("Калькутта" to "Калькутта"),
        "GOI" to ("Даболим" to "Гоа"),
        "GOX" to ("Мопа" to "Гоа"),
        "KTM" to ("Трибхуван" to "Катманду"),
        "SZX" to ("Баоань" to "Шэньчжэнь"),
        "CTU" to ("Шуанлю" to "Чэнду"),
        "TFU" to ("Тяньфу" to "Чэнду"),
        "CKG" to ("Цзянбэй" to "Чунцин"),
        "XIY" to ("Сяньян" to "Сиань"),
        "KMG" to ("Чаншуй" to "Куньмин"),
        "HGH" to ("Сяошань" to "Ханчжоу"),
        "NKG" to ("Лукоу" to "Нанкин"),
        "SYD" to ("Кингсфорд Смит" to "Сидней"),
        "MEL" to ("Тулламарин" to "Мельбурн"),
        "BNE" to ("Брисбен" to "Брисбен"),
        "PER" to ("Перт" to "Перт"),
        "AKL" to ("Окленд" to "Окленд"),
        "NAN" to ("Нади" to "Нади"),
        "CXI" to ("Кэссиди" to "Киритимати"),
        "PPT" to ("Фааа" to "Папеэте"),
        "APW" to ("Фалеоло" to "Апиа"),
        "TBU" to ("Фуаамоту" to "Нукуалофа"),
        "GUM" to ("Гуам" to "Гуам"),
        // Южная Америка
        "GRU" to ("Гуарульюс" to "Сан-Паулу"),
        "GIG" to ("Галеан" to "Рио-де-Жанейро"),
        "EZE" to ("Эсейса" to "Буэнос-Айрес"),
        "SCL" to ("Артуро Мерино Бенитес" to "Сантьяго"),
        "BOG" to ("Эль-Дорадо" to "Богота"),
        "LIM" to ("Хорхе Чавес" to "Лима"),
        // Россия (региональные и малые города)
        "ABA" to ("Абакан" to "Абакан"),
        "ACS" to ("Ачинск" to "Ачинск"),
        "ADH" to ("Алдан" to "Алдан"),
        "AEM" to ("Амгу" to "Амгу"),
        "AMV" to ("Амдерма" to "Амдерма"),
        "ASF" to ("Нариманово" to "Астрахань"),
        "BAX" to ("Михайловка" to "Барнаул"),
        "BCX" to ("Белорецк" to "Белорецк"),
        "BGN" to ("Белая Гора" to "Белая Гора"),
        "BKA" to ("Быково" to "Москва"),
        "BQG" to ("Богородское" to "Богородское"),
        "BTK" to ("Братск" to "Братск"),
        "BVJ" to ("Бованенково" to "Бованенково"),
        "BVV" to ("Буревестник" to "Итуруп"),
        "BWO" to ("Балаково" to "Балаково"),
        "BZK" to ("Брянск" to "Брянск"),
        "CEE" to ("Череповец" to "Череповец"),
        "CKH" to ("Чокурдах" to "Чокурдах"),
        "CKL" to ("Чкаловский" to "Москва"),
        "CSH" to ("Соловки" to "Соловецкие острова"),
        "CSY" to ("Чебоксары" to "Чебоксары"),
        "CYX" to ("Черский" to "Черский"),
        "DEE" to ("Менделеево" to "Южно-Курильск"),
        "DKS" to ("Диксон" to "Диксон"),
        "DYR" to ("Угольный" to "Анадырь"),
        "EIE" to ("Енисейск" to "Енисейск"),
        "EIK" to ("Ейск" to "Ейск"),
        "EKS" to ("Шахтёрск" to "Шахтёрск"),
        "ERG" to ("Ербогачён" to "Ербогачён"),
        "ESL" to ("Элиста" to "Элиста"),
        "GDG" to ("Магдагачи" to "Магдагачи"),
        "GRV" to ("Северный" to "Грозный"),
        "GSV" to ("Гагарин" to "Саратов"),
        "GVN" to ("Майгатка" to "Советская Гавань"),
        "GYG" to ("Маган" to "Маган"),
        "HTG" to ("Хатанга" to "Хатанга"),
        "IAA" to ("Игарка" to "Игарка"),
        "IAR" to ("Туношна" to "Ярославль"),
        "IGT" to ("Магас" to "Магас"),
        "IJK" to ("Ижевск" to "Ижевск"),
        "IKS" to ("Тикси" to "Тикси"),
        "IKT" to ("Иркутск" to "Иркутск"),
        "INA" to ("Инта" to "Инта"),
        "IRM" to ("Игрим" to "Игрим"),
        "IWA" to ("Иваново-Южный" to "Иваново"),
        "KCK" to ("Киренск" to "Киренск"),
        "KDY" to ("Тёплый Ключ" to "Тёплый Ключ"),
        "KEJ" to ("Кемерово" to "Кемерово"),
        "KGP" to ("Когалым" to "Когалым"),
        "KKQ" to ("Красноселькуп" to "Красноселькуп"),
        "KLD" to ("Мигалово" to "Тверь"),
        "KLF" to ("Грабцево" to "Калуга"),
        "KMW" to ("Сокеркино" to "Кострома"),
        "KPW" to ("Кепервеем" to "Кепервеем"),
        "KRO" to ("Курган" to "Курган"),
        "KSZ" to ("Котлас" to "Котлас"),
        "KVK" to ("Хибины" to "Апатиты"),
        "KVM" to ("Марково" to "Марково"),
        "KVX" to ("Победилово" to "Киров"),
        "KXD" to ("Кондинское" to "Кондинское"),
        "KXK" to ("Хурба" to "Комсомольск-на-Амуре"),
        "KYZ" to ("Кызыл" to "Кызыл"),
        "LDG" to ("Лешуконское" to "Лешуконское"),
        "LNX" to ("Смоленск-Южный" to "Смоленск"),
        "LPK" to ("Липецк" to "Липецк"),
        "MCX" to ("Уйташ" to "Махачкала"),
        "MJZ" to ("Мирный" to "Мирный"),
        "MQF" to ("Магнитогорск" to "Магнитогорск"),
        "MQJ" to ("Мома" to "Хонуу"),
        "NAL" to ("Нальчик" to "Нальчик"),
        "NEF" to ("Нефтекамск" to "Нефтекамск"),
        "NER" to ("Чульман" to "Нерюнгри"),
        "NFG" to ("Нефтеюганск" to "Нефтеюганск"),
        "NLI" to ("Николаевск-на-Амуре" to "Николаевск-на-Амуре"),
        "NNM" to ("Нарьян-Мар" to "Нарьян-Мар"),
        "NOJ" to ("Ноябрьск" to "Ноябрьск"),
        "NOZ" to ("Спиченково" to "Новокузнецк"),
        "NSK" to ("Алыкель" to "Норильск"),
        "NYA" to ("Нягань" to "Нягань"),
        "NYM" to ("Надым" to "Надым"),
        "NYR" to ("Нюрба" to "Нюрба"),
        "ODO" to ("Бодайбо" to "Бодайбо"),
        "OEL" to ("Орёл-Южный" to "Орёл"),
        "OGZ" to ("Беслан" to "Владикавказ"),
        "OHH" to ("Оха" to "Оха"),
        "OHO" to ("Охотск" to "Охотск"),
        "OKT" to ("Октябрьский" to "Октябрьский"),
        "OLZ" to ("Олёкминск" to "Олёкминск"),
        "ONK" to ("Оленёк" to "Оленёк"),
        "OSF" to ("Остафьево" to "Москва"),
        "OSW" to ("Орск" to "Орск"),
        "OVS" to ("Советский" to "Советский"),
        "PEX" to ("Печора" to "Печора"),
        "PEZ" to ("Пенза" to "Пенза"),
        "PKV" to ("Кресты" to "Псков"),
        "PVS" to ("Бухта Провидения" to "Провидения"),
        "PWE" to ("Певек" to "Певек"),
        "PYJ" to ("Полярный" to "Удачный"),
        "RGK" to ("Горно-Алтайск" to "Горно-Алтайск"),
        "RVI" to ("Ростов-на-Дону" to "Ростов-на-Дону"),
        "RYB" to ("Староселье" to "Рыбинск"),
        "RZN" to ("Турлатово" to "Рязань"),
        "SBT" to ("Сабетта" to "Сабетта"),
        "SLY" to ("Салехард" to "Салехард"),
        "SUY" to ("Сунтар" to "Сунтар"),
        "SWT" to ("Стрежевой" to "Стрежевой"),
        "SWV" to ("Северо-Эвенск" to "Эвенск"),
        "SYS" to ("Саскылах" to "Саскылах"),
        "TBW" to ("Донское" to "Тамбов"),
        "TGK" to ("Таганрог-Южный" to "Таганрог"),
        "TGP" to ("Подкаменная Тунгуска" to "Бор"),
        "THX" to ("Туруханск" to "Туруханск"),
        "TLK" to ("Талакан" to "Талакан"),
        "TLY" to ("Пластун" to "Пластун"),
        "TOF" to ("Богашёво" to "Томск"),
        "TOX" to ("Ремезов" to "Тобольск"),
        "TQL" to ("Тарко-Сале" to "Тарко-Сале"),
        "TYD" to ("Тында" to "Тында"),
        "UCT" to ("Ухта" to "Ухта"),
        "UEN" to ("Уренгой" to "Уренгой"),
        "UIK" to ("Усть-Илимск" to "Усть-Илимск"),
        "UKG" to ("Усть-Куйга" to "Усть-Куйга"),
        "UKX" to ("Усть-Кут" to "Усть-Кут"),
        "ULK" to ("Ленск" to "Ленск"),
        "ULV" to ("Баратаевка" to "Ульяновск"),
        "UMS" to ("Усть-Мая" to "Усть-Мая"),
        "URJ" to ("Урай" to "Урай"),
        "URS" to ("Восточный" to "Курск"),
        "USK" to ("Усинск" to "Усинск"),
        "USR" to ("Усть-Нера" to "Усть-Нера"),
        "UTS" to ("Усть-Цильма" to "Усть-Цильма"),
        "UUA" to ("Бугульма" to "Бугульма"),
        "VGD" to ("Вологда" to "Вологда"),
        "VHV" to ("Верхневилюйск" to "Верхневилюйск"),
        "VKT" to ("Воркута" to "Воркута"),
        "VLU" to ("Великие Луки" to "Великие Луки"),
        "VRI" to ("Варандей" to "Варандей"),
        "VUS" to ("Великий Устюг" to "Великий Устюг"),
        "VYI" to ("Вилюйск" to "Вилюйск"),
        "YMK" to ("Мыс Каменный" to "Мыс Каменный"),
        "ZIX" to ("Жиганск" to "Жиганск"),
        "ZKP" to ("Зырянка" to "Зырянка"),
        "ZZO" to ("Зональное" to "Тымовское"),
    )

    /** Привычные английские названия: в исходном справочнике вместо города часто указан пригород или район. */
    private val englishCityByIata = mapOf(
        "KEF" to "Reykjavik",
        "YUL" to "Montreal",
        "BRU" to "Brussels",
        "FRA" to "Frankfurt",
        "CGN" to "Cologne",
        "DUS" to "Düsseldorf",
        "HEL" to "Helsinki",
        "MAN" to "Manchester",
        "LTN" to "London",
        "EDI" to "Edinburgh",
        "STN" to "London",
        "OSL" to "Oslo",
        "KRK" to "Krakow",
        "GDN" to "Gdansk",
        "MRU" to "Mauritius",
        "SEZ" to "Seychelles",
        "EWR" to "New York",
        "IAD" to "Washington",
        "DFW" to "Dallas",
        "RDU" to "Raleigh",
        "TIA" to "Tirana",
        "ZAG" to "Zagreb",
        "AGP" to "Malaga",
        "PMI" to "Palma",
        "LYS" to "Lyon",
        "MRS" to "Marseille",
        "NCE" to "Nice",
        "CDG" to "Paris",
        "ORY" to "Paris",
        "ATH" to "Athens",
        "MXP" to "Milan",
        "BGY" to "Milan",
        "LIN" to "Milan",
        "VCE" to "Venice",
        "NAP" to "Naples",
        "LJU" to "Ljubljana",
        "MLA" to "Malta",
        "OTP" to "Bucharest",
        "ADB" to "Izmir",
        "SKP" to "Skopje",
        "CUN" to "Cancun",
        "PTY" to "Panama City",
        "BAH" to "Bahrain",
        "DMM" to "Dammam",
        "MCT" to "Muscat",
        "GUM" to "Guam",
        "KOA" to "Kona",
        "LIH" to "Lihue",
        "HNL" to "Honolulu",
        "OGG" to "Maui",
        "TPE" to "Taipei",
        "NRT" to "Tokyo",
        "MNL" to "Manila",
        "EZE" to "Buenos Aires",
        "GIG" to "Rio de Janeiro",
        "GRU" to "Sao Paulo",
        "MFM" to "Macau",
        "GOX" to "Goa",
        "GOI" to "Goa",
        "CXR" to "Nha Trang",
        "HAN" to "Hanoi",
        "DPS" to "Bali",
        "KUL" to "Kuala Lumpur",
        "SYD" to "Sydney",
        "TFU" to "Chengdu",
        "CTU" to "Chengdu",
    )

    internal fun russianCity(iata: String?): String? =
        iata?.trim()?.uppercase()?.let { extraRussianAirportByIata[it]?.second }

    internal fun withRussianAirportLabels(entry: AirportEntry): AirportEntry {
        val (name, city) = extraRussianAirportLabels[entry.icao]
            ?: extraRussianAirportByIata[entry.iata.uppercase()]
            ?: return entry
        return entry.copy(
            nameRu = name,
            cityRu = city,
            cityEn = englishCityByIata[entry.iata.uppercase()] ?: entry.cityEn,
            searchKeywords = (entry.searchKeywords + entry.nameRu + entry.cityRu).distinct(),
        )
    }

    private val bundledAirports: List<AirportEntry> = listOf(
        // Москва и область
        AirportEntry("SVO", "UUEE", "Шереметьево", "Sheremetyevo", "Москва", "Moscow", "RU", 55.97264, 37.41458, listOf("шереметьево", "шарик")),
        AirportEntry("DME", "UUDD", "Домодедово", "Domodedovo", "Москва", "Moscow", "RU", 55.40879, 37.90636, listOf("домодедово", "дед")),
        AirportEntry("VKO", "UUWW", "Внуково", "Vnukovo", "Москва", "Moscow", "RU", 55.59153, 37.26149, listOf("внуково")),
        AirportEntry("ZIA", "UUBW", "Жуковский", "Zhukovsky", "Москва", "Moscow", "RU", 55.56167, 38.11806, listOf("жуковский", "раменское")),

        // Санкт-Петербург
        AirportEntry("LED", "ULLI", "Пулково", "Pulkovo", "Санкт-Петербург", "St. Petersburg", "RU", 59.80029, 30.26250, listOf("пулково", "питер", "спб", "Петербург", "Saint Petersburg", "Saint-Petersburg")),

        // Юг России
        AirportEntry("AER", "URSS", "Сочи (Адлер)", "Sochi", "Сочи", "Sochi", "RU", 43.44993, 39.95658, listOf("адлер", "сочи")),
        AirportEntry("MRV", "URMM", "Минеральные Воды", "Mineralnye Vody", "Минеральные Воды", "Mineralnye Vody", "RU", 44.22507, 43.08188, listOf("минводы", "кмв")),
        AirportEntry("VOG", "URWW", "Гумрак", "Gumrak", "Волгоград", "Volgograd", "RU", 48.78160, 44.34680, listOf("гумрак", "волгоград")),
        AirportEntry("STW", "URMT", "Шпаковское", "Shpakovskoye", "Ставрополь", "Stavropol", "RU", 45.10920, 42.11280, listOf("ставрополь")),
        AirportEntry("KRR", "URKK", "Пашковский", "Pashkovsky", "Краснодар", "Krasnodar", "RU", 45.03470, 39.17060, listOf("краснодар", "пашковский")),
        AirportEntry("AAQ", "URKA", "Витязево", "Vityazevo", "Анапа", "Anapa", "RU", 45.00210, 37.34730, listOf("анапа", "витязево")),
        AirportEntry("GDZ", "URKG", "Геленджик", "Gelendzhik", "Геленджик", "Gelendzhik", "RU", 44.57140, 38.01250, listOf("геленджик")),
        AirportEntry("ROV", "URRP", "Платов", "Platov", "Ростов-на-Дону", "Rostov-on-Don", "RU", 47.48210, 39.92390, listOf("платов", "ростов")),
        AirportEntry("EGO", "UUOB", "Белгород", "Belgorod", "Белгород", "Belgorod", "RU", 50.64380, 36.59010, listOf("белгород")),
        AirportEntry("VOZ", "UUOO", "Чертовицкое", "Chertovitskoye", "Воронеж", "Voronezh", "RU", 51.81430, 39.22960, listOf("воронеж")),

        // Поволжье и Урал
        AirportEntry("KZN", "UWKD", "Габдуллы Тукая", "Kazan", "Казань", "Kazan", "RU", 55.60619, 49.27873, listOf("казань")),
        AirportEntry("SVX", "USSS", "Кольцово", "Koltsovo", "Екатеринбург", "Yekaterinburg", "RU", 56.74311, 60.80273, listOf("кольцово", "екатеринбург", "ебург")),
        AirportEntry("KUF", "UWWW", "Курумоч", "Kurumoch", "Самара", "Samara", "RU", 53.50497, 50.16434, listOf("курумоч", "самара", "тольятти")),
        AirportEntry("UFA", "UWUU", "Мустая Карима", "Ufa", "Уфа", "Ufa", "RU", 54.55750, 55.87440, listOf("уфа")),
        AirportEntry("PEE", "USPP", "Большое Савино", "Bolshoye Savino", "Пермь", "Perm", "RU", 57.91450, 56.02120, listOf("пермь", "савино")),
        AirportEntry("CEK", "USCC", "Баландино", "Balandino", "Челябинск", "Chelyabinsk", "RU", 55.30580, 61.50330, listOf("челябинск", "баландино")),
        AirportEntry("GOJ", "UWGG", "Стригино", "Strigino", "Нижний Новгород", "Nizhny Novgorod", "RU", 56.23000, 43.78440, listOf("нижний новгород", "стригино")),
        AirportEntry("REN", "UWOO", "Юрий Гагарин", "Orenburg", "Оренбург", "Orenburg", "RU", 51.79630, 55.45720, listOf("оренбург")),
        AirportEntry("NBC", "UWKE", "Бегишево", "Begishevo", "Нижнекамск / Наб. Челны", "Nizhnekamsk", "RU", 55.56360, 52.10310, listOf("бегишево", "нижнекамск", "челны")),
        AirportEntry("ULY", "UWLW", "Баратаевка", "Baratayevka", "Ульяновск", "Ulyanovsk", "RU", 54.26830, 48.22670, listOf("ульяновск", "баратаевка")),
        AirportEntry("SKX", "UWPS", "Саранск", "Saransk", "Саранск", "Saransk", "RU", 54.12750, 45.21720, listOf("саранск")),
        AirportEntry("CHE", "UWKS", "Чебоксары", "Cheboksary", "Чебоксары", "Cheboksary", "RU", 56.09000, 47.34750, listOf("чебоксары")),

        // Сибирь
        AirportEntry("OVB", "UNNT", "Толмачево", "Tolmachevo", "Новосибирск", "Novosibirsk", "RU", 55.01262, 82.65066, listOf("толмачево", "новосибирск", "новосиб")),
        AirportEntry("KJA", "UNKL", "Дмитрий Хворостовский", "Krasnoyarsk", "Красноярск", "Krasnoyarsk", "RU", 56.17280, 92.49330, listOf("емельяново", "красноярск")),
        AirportEntry("OMS", "UNOO", "Центральный", "Tsentralny", "Омск", "Omsk", "RU", 54.95720, 73.31060, listOf("омск")),
        AirportEntry("TJM", "USTR", "Рощино", "Roshchino", "Тюмень", "Tyumen", "RU", 57.18120, 65.34830, listOf("рощино", "тюмень")),
        AirportEntry("IRK", "UIII", "Иркутск", "Irkutsk", "Иркутск", "Irkutsk", "RU", 52.26800, 104.38900, listOf("иркутск")),
        AirportEntry("SGC", "USRR", "Фарман Салманов", "Surgut", "Сургут", "Surgut", "RU", 61.34360, 73.40190, listOf("сургут")),
        AirportEntry("NUX", "USMU", "Новый Уренгой", "Novy Urengoy", "Новый Уренгой", "Novy Urengoy", "RU", 66.07330, 76.51670, listOf("новый уренгой")),
        AirportEntry("NJC", "USNN", "Нижневартовск", "Nizhnevartovsk", "Нижневартовск", "Nizhnevartovsk", "RU", 60.94940, 76.48330, listOf("нижневартовск")),
        AirportEntry("HMA", "USHM", "Ханты-Мансийск", "Khanty-Mansiysk", "Ханты-Мансийск", "Khanty-Mansiysk", "RU", 61.02860, 69.09640, listOf("ханты")),
        AirportEntry("BQX", "UNBB", "Герман Титов", "Barnaul", "Барнаул", "Barnaul", "RU", 53.36360, 83.53860, listOf("барнаул")),
        AirportEntry("UUD", "UIUU", "Байкал", "Baikal", "Улан-Удэ", "Ulan-Ude", "RU", 51.80780, 107.43800, listOf("улан-удэ", "байкал")),
        AirportEntry("HTA", "UIAA", "Кадала", "Kadala", "Чита", "Chita", "RU", 52.02610, 113.30600, listOf("чита", "кадала")),

        // Дальний Восток
        AirportEntry("VVO", "UHWW", "Кневичи", "Knevichi", "Владивосток", "Vladivostok", "RU", 43.39900, 132.14800, listOf("кневичи", "владивосток")),
        AirportEntry("KHV", "UHHH", "Геннадий Невельской", "Khabarovsk", "Хабаровск", "Khabarovsk", "RU", 48.52800, 135.18800, listOf("хабаровск")),
        AirportEntry("YKS", "UEEE", "Платон Ойунский", "Yakutsk", "Якутск", "Yakutsk", "RU", 62.09330, 129.77100, listOf("якутск")),
        AirportEntry("PKC", "UHPP", "Елизово", "Yelizovo", "Петропавловск-Камчатский", "Petropavlovsk", "RU", 53.16780, 158.45400, listOf("елизово", "камчатка")),
        AirportEntry("UUS", "UHSS", "Хомутово", "Khomutovo", "Южно-Сахалинск", "Yuzhno-Sakhalinsk", "RU", 46.88860, 142.71700, listOf("сахалин", "южно-сахалинск")),
        AirportEntry("BQS", "UHBB", "Игнатьево", "Ignatyevo", "Благовещенск", "Blagoveshchensk", "RU", 50.42530, 127.41400, listOf("благовещенск")),
        AirportEntry("GDX", "UHMM", "Сокол", "Sokol", "Магадан", "Magadan", "RU", 59.91080, 150.51800, listOf("магадан", "сокол")),

        // Север и Северо-Запад
        AirportEntry("KGD", "UMKK", "Храброво", "Khrabrovo", "Калининград", "Kaliningrad", "RU", 54.89000, 20.59250, listOf("храброво", "калининград")),
        AirportEntry("ARH", "ULAA", "Талаги", "Talagi", "Архангельск", "Arkhangelsk", "RU", 64.60030, 40.71670, listOf("архангельск", "талаги")),
        AirportEntry("MMK", "ULMS", "Мурманск", "Murmansk", "Мурманск", "Murmansk", "RU", 68.78170, 32.75080, listOf("мурманск")),
        AirportEntry("PES", "ULPB", "Бесовец", "Besovets", "Петрозаводск", "Petrozavodsk", "RU", 61.88560, 34.15470, listOf("петрозаводск", "карелия")),
        AirportEntry("SCW", "UUYY", "Сыктывкар", "Syktyvkar", "Сыктывкар", "Syktyvkar", "RU", 61.64720, 50.85080, listOf("сыктывкар")),

        // Популярные зарубежные хабы
        AirportEntry("IST", "LTFM", "Стамбул Новый", "Istanbul Airport", "Стамбул", "Istanbul", "TR",
            41.27530, 28.75190, listOf("стамбул", "istanbul"), timeZoneId = "Europe/Istanbul"),
        AirportEntry("SAW", "LTFJ", "Сабиха Гёкчен", "Sabiha Gokcen", "Стамбул", "Istanbul", "TR", 40.89860, 29.30920, listOf("сабиха")),
        AirportEntry("AYT", "LTAI", "Анталья", "Antalya Airport", "Анталья", "Antalya", "TR", 36.89870, 30.80050, listOf("анталья", "antalya")),
        AirportEntry("DLM", "LTBS", "Даламан", "Dalaman", "Даламан", "Dalaman", "TR", 36.71310, 28.79250, listOf("даламан", "мармарис", "фетхие")),
        AirportEntry("BJV", "LTFE", "Милас-Бодрум", "Milas-Bodrum", "Бодрум", "Bodrum", "TR", 37.25060, 27.66440, listOf("бодрум")),
        AirportEntry("DXB", "OMDB", "Дубай Международный", "Dubai International", "Дубай", "Dubai", "AE", 25.25280, 55.36440, listOf("дубай", "dubai")),
        AirportEntry("DWC", "OMDW", "Аль-Мактум", "Al Maktoum", "Дубай", "Dubai", "AE", 24.89610, 55.16140, listOf("аль-мактум")),
        AirportEntry("SHJ", "OMSJ", "Шарджа", "Sharjah", "Шарджа", "Sharjah", "AE", 25.32860, 55.51720, listOf("шарджа")),
        AirportEntry("AUH", "OMAA", "Зайед (Абу-Даби)", "Zayed International", "Абу-Даби", "Abu Dhabi", "AE", 24.43300, 54.65110, listOf("абу-даби")),
        AirportEntry("DOH", "OTHH", "Хамад", "Hamad International", "Доха", "Doha", "QA", 25.27310, 51.60810, listOf("доха", "катар")),
        AirportEntry("TAS", "UTTT", "Ислам Каримов", "Tashkent", "Ташкент", "Tashkent", "UZ", 41.25790, 69.28120, listOf("ташкент")),
        AirportEntry("SKD", "UTSS", "Самарканд", "Samarkand", "Самарканд", "Samarkand", "UZ", 39.70060, 66.98420, listOf("самарканд")),
        AirportEntry("ALA", "UAAA", "Алматы", "Almaty", "Алматы", "Almaty", "KZ", 43.35210, 77.04050, listOf("алматы", "алма-ата")),
        AirportEntry("NQZ", "UACC", "Нурсултан Назарбаев", "Astana", "Астана", "Astana", "KZ", 51.02220, 71.46690, listOf("астана", "нурсултан")),
        AirportEntry("CIT", "UAII", "Шымкент", "Shymkent", "Шымкент", "Shymkent", "KZ", 42.36470, 69.47890, listOf("шымкент")),
        AirportEntry("FRU", "UCFM", "Манас", "Manas", "Бишкек", "Bishkek", "KG", 43.06130, 74.47760, listOf("бишкек", "манас")),
        AirportEntry("OSS", "UCFO", "Ош", "Osh", "Ош", "Osh", "KG", 40.60900, 72.79330, listOf("ош")),
        AirportEntry("DYU", "UTDD", "Душанбе", "Dushanbe", "Душанбе", "Dushanbe", "TJ", 38.54330, 68.82500, listOf("душанбе")),
        AirportEntry("EVN", "UDYZ", "Звартноц", "Zvartnots", "Ереван", "Yerevan", "AM", 40.14730, 44.39590, listOf("ереван", "звартноц")),
        AirportEntry("GYD", "UBBB", "Гейдар Алиев", "Heydar Aliyev", "Баку", "Baku", "AZ", 40.46750, 50.04670, listOf("баку")),
        AirportEntry("TBS", "UGTB", "Шота Руставели", "Tbilisi", "Тбилиси", "Tbilisi", "GE", 41.66920, 44.95470, listOf("тбилиси")),
        AirportEntry("BUS", "UGSB", "Батуми", "Batumi", "Батуми", "Batumi", "GE", 41.61030, 41.59970, listOf("батуми")),
        AirportEntry("MSQ", "UMMS", "Минск-2", "Minsk National", "Минск", "Minsk", "BY", 53.88250, 28.03080, listOf("минск")),
        AirportEntry("HRG", "HEGN", "Хургада", "Hurghada", "Хургада", "Hurghada", "EG", 27.17830, 33.79940, listOf("хургада")),
        AirportEntry("SSH", "HESH", "Шарм-эль-Шейх", "Sharm El Sheikh", "Шарм-эль-Шейх", "Sharm El Sheikh", "EG", 27.97720, 34.39500, listOf("шарм")),
        AirportEntry("CAI", "HECA", "Каир", "Cairo International", "Каир", "Cairo", "EG", 30.12190, 31.40560, listOf("каир")),
        AirportEntry("BKK", "VTBS", "Суварнабхуми", "Suvarnabhumi", "Бангкок", "Bangkok", "TH", 13.69000, 100.75010, listOf("бангкок")),
        AirportEntry("HKT", "VTSP", "Пхукет", "Phuket", "Пхукет", "Phuket", "TH", 8.11320, 98.31690, listOf("пхукет")),
        AirportEntry("MLE", "VRMM", "Велана", "Velana", "Мале", "Malé", "MV", 4.19180, 73.52910, listOf("мале", "мальдивы")),
        AirportEntry("CMB", "VCBI", "Бандаранаике", "Bandaranaike", "Коломбо", "Colombo", "LK", 7.18080, 79.88410, listOf("коломбо", "шри-ланка")),
        AirportEntry("PEK", "ZBAA", "Шоуду", "Capital", "Пекин", "Beijing", "CN", 40.08010, 116.58500, listOf("пекин")),
        AirportEntry("PKX", "ZBAD", "Дасин", "Daxing", "Пекин", "Beijing", "CN", 39.50920, 116.41060, listOf("дасин")),
        AirportEntry("PVG", "ZSPD", "Пудун", "Pudong", "Шанхай", "Shanghai", "CN", 31.14430, 121.80830, listOf("шанхай")),
        AirportEntry("CAN", "ZGGG", "Байюнь", "Baiyun", "Гуанчжоу", "Guangzhou", "CN", 23.39240, 113.29880, listOf("гуанчжоу")),
        AirportEntry("DEL", "VIDP", "Индира Ганди", "Indira Gandhi", "Дели", "Delhi", "IN", 28.55620, 77.10000, listOf("дели", "индия")),
        AirportEntry("TGD", "LYPG", "Аэропорт Подгорица", "Podgorica Airport", "Подгорица", "Podgorica", "ME",
            42.3594, 19.2519, listOf("Голубовци", "Golubovci", "Черногория", "Montenegro"), timeZoneId = "Europe/Podgorica"),
        AirportEntry("BEG", "LYBE", "Никола Тесла", "Nikola Tesla", "Белград", "Belgrade", "RS", 44.81840, 20.30910, listOf("белград", "сербия")),
    )

    private val curatedAirlines: List<AirlineEntry> = listOf(
        // Россия и СНГ
        AirlineEntry("SU", "AFL", "Аэрофлот", "Aeroflot", "AFL"),
        AirlineEntry("S7", "SBI", "S7 Airlines", "S7 Airlines", "SBI"),
        AirlineEntry("DP", "PBD", "Победа", "Pobeda", "PBD"),
        AirlineEntry("U6", "SVR", "Уральские авиалинии", "Ural Airlines", "SVR"),
        AirlineEntry("UT", "UTA", "ЮТэйр", "UTair", "UTA"),
        AirlineEntry("FV", "SDM", "Россия", "Rossiya Airlines", "SDM"),
        AirlineEntry("N4", "NWS", "Nordwind Airlines", "Nordwind", "NWS"),
        AirlineEntry("WZ", "RWZ", "Red Wings", "Red Wings", "RWZ"),
        AirlineEntry("YC", "LLM", "Ямал", "Yamal Airlines", "LLM"),
        AirlineEntry("A4", "AZO", "Азимут", "Azimuth", "AZO"),
        AirlineEntry("5N", "AUL", "Smartavia", "Smartavia", "AUL"),
        AirlineEntry("7R", "RLU", "РусЛайн", "RusLine", "RLU"),
        AirlineEntry("I8", "IZA", "Ижавиа", "Izhavia", "IZA"),
        AirlineEntry("R3", "SYL", "Якутия", "Yakutia Airlines", "SYL"),
        AirlineEntry("6R", "DRU", "Алроса", "Alrosa", "DRU"),
        AirlineEntry("IO", "SBK", "ИрАэро", "IrAero", "SBK"),
        AirlineEntry("KUV", "KUV", "Красавиа", "KrasAvia", "KUV"),
        AirlineEntry("GH", "GHF", "Грозный Авиа", "Grozny Avia", "GHF"),
        AirlineEntry("EO", "IKR", "Икар", "Ikar", "IKR"),

        // Европа
        AirlineEntry("TK", "THY", "Turkish Airlines", "Turkish Airlines", "THY"),
        AirlineEntry("LH", "DLH", "Люфтганза", "Lufthansa", "DLH"),
        AirlineEntry("AF", "AFR", "Эйр Франс", "Air France", "AFR"),
        AirlineEntry("BA", "BAW", "Бритиш Эйрвейз", "British Airways", "BAW"),
        AirlineEntry("KL", "KLM", "КЛМ", "KLM", "KLM"),
        AirlineEntry("IB", "IBE", "Иберия", "Iberia", "IBE"),
        AirlineEntry("AZ", "ITY", "Ита Эйрвейз", "ITA Airways", "ITY"),
        AirlineEntry("OS", "AUA", "Австрийские авиалинии", "Austrian Airlines", "AUA"),
        AirlineEntry("LX", "SWR", "Свисс", "Swiss International", "SWR"),
        AirlineEntry("SK", "SAS", "Скандинавские авиалинии", "SAS", "SAS"),
        AirlineEntry("AY", "FIN", "Финнэйр", "Finnair", "FIN"),
        AirlineEntry("TP", "TAP", "ТАП Португал", "TAP Air Portugal", "TAP"),
        AirlineEntry("LO", "LOT", "ЛОТ Польские авиалинии", "LOT Polish Airlines", "LOT"),
        AirlineEntry("EI", "EIN", "Эр Ирланд", "Aer Lingus", "EIN"),
        AirlineEntry("A3", "AEE", "Эджейл Эйрлайнз", "Aegean Airlines", "AEE"),
        AirlineEntry("OK", "CSA", "Чешские авиалинии", "Czech Airlines", "CSA"),
        AirlineEntry("BT", "BTI", "Эйр Балтик", "airBaltic", "BTI"),
        AirlineEntry("RO", "ROT", "Таром", "TAROM", "ROT"),
        AirlineEntry("JU", "ASL", "Эйр Сербия", "Air Serbia", "ASL"),
        AirlineEntry("W6", "WZZ", "Визз Эйр", "Wizz Air", "WZZ"),
        AirlineEntry("EZY", "EZY", "ИзиДжет", "easyJet", "EZY"),
        AirlineEntry("RYR", "RYR", "Райанэйр", "Ryanair", "RYR"),
        AirlineEntry("VLG", "VLG", "Вьюлинг", "Vueling", "VLG"),
        AirlineEntry("PC", "PGT", "Пегасус Эйрлайнз", "Pegasus", "PGT"),
        AirlineEntry("2S", "STW", "Southwind Airlines", "Southwind Airlines", "STW"),

        // Ближний Восток и Африка
        AirlineEntry("EK", "UAE", "Эмирейтс", "Emirates", "UAE"),
        AirlineEntry("QR", "QTR", "Катарские авиалинии", "Qatar Airways", "QTR"),
        AirlineEntry("FZ", "FDB", "Флайдубай", "flydubai", "FDB"),
        AirlineEntry("EY", "ETD", "Этихад Эйрвэйз", "Etihad Airways", "ETD"),
        AirlineEntry("GF", "GFA", "Галф Эйр", "Gulf Air", "GFA"),
        AirlineEntry("WY", "OMA", "Оман Эйр", "Oman Air", "OMA"),
        AirlineEntry("SV", "SVA", "Сауди Аравиан Эйрлайнз", "Saudia", "SVA"),
        AirlineEntry("ME", "MEA", "МЕА", "Middle East Airlines", "MEA"),
        AirlineEntry("RJ", "RJA", "Иорданские авиалинии", "Royal Jordanian", "RJA"),
        AirlineEntry("MS", "MSR", "ЕгиптЭйр", "EgyptAir", "MSR"),
        AirlineEntry("AT", "RAM", "Роял Эйр Марок", "Royal Air Maroc", "RAM"),
        AirlineEntry("ET", "ETH", "Эфиопские авиалинии", "Ethiopian Airlines", "ETH"),
        AirlineEntry("KQ", "KQA", "Кения Эйрвэйз", "Kenya Airways", "KQA"),

        // Азия и Китай
        AirlineEntry("HU", "CHH", "Хайнань Эйрлайнз", "Hainan Airlines", "CHH"),
        AirlineEntry("CZ", "CSN", "Чайна Саутерн", "China Southern", "CSN"),
        AirlineEntry("MU", "CES", "Чайна Истерн", "China Eastern", "CES"),
        AirlineEntry("CA", "CCA", "Эйр Китай", "Air China", "CCA"),
        AirlineEntry("CX", "CPA", "Катай Пасифик", "Cathay Pacific", "CPA"),
        AirlineEntry("SQ", "SIA", "Сигапурские авиалинии", "Singapore Airlines", "SIA"),
        AirlineEntry("MH", "MAS", "Малайзия Эйрлайнз", "Malaysia Airlines", "MAS"),
        AirlineEntry("TG", "THA", "Тай Эйрвэйз", "Thai Airways", "THA"),
        AirlineEntry("VN", "HVN", "Вьетнам Эйрлайнз", "Vietnam Airlines", "HVN"),
        AirlineEntry("GA", "GIA", "Гаруда Индонезия", "Garuda Indonesia", "GIA"),
        AirlineEntry("JL", "JAL", "Джапан Эйрлайнз", "Japan Airlines", "JAL"),
        AirlineEntry("NH", "ANA", "Олл Ниппон Эйрвэйз", "ANA", "ANA"),
        AirlineEntry("KE", "KAL", "Корейские авиалинии", "Korean Air", "KAL"),
        AirlineEntry("OZ", "AAR", "Азиана Эйрлайнз", "Asiana Airlines", "AAR"),
        AirlineEntry("BR", "EVA", "Эва Эйр", "EVA Air", "EVA"),
        AirlineEntry("CI", "CAL", "Чайна Эйрлайнз", "China Airways", "CAL"),
        AirlineEntry("AI", "AIC", "Эр Индия", "Air India", "AIC"),
        AirlineEntry("6E", "IGO", "ИнДиго", "IndiGo", "IGO"),

        // Северная и Южная Америка, Океания
        AirlineEntry("DL", "DAL", "Дельта Эйр Лайнз", "Delta Air Lines", "DAL"),
        AirlineEntry("UA", "UAL", "Юнайтед Эйрлайнз", "United Airlines", "UAL"),
        AirlineEntry("AA", "AAL", "Американ Эйрлайнз", "American Airlines", "AAL"),
        AirlineEntry("B6", "JBU", "ДжетБлю", "JetBlue Airways", "JBU"),
        AirlineEntry("WN", "SWA", "Саутвест Эйрлайнз", "Southwest Airlines", "SWA"),
        AirlineEntry("AS", "ASA", "Аляска Эйрлайнз", "Alaska Airlines", "ASA"),
        AirlineEntry("AC", "ACA", "Эр Канада", "Air Canada", "ACA"),
        AirlineEntry("WS", "WJA", "УэстДжет", "WestJet", "WJA"),
        AirlineEntry("AM", "AMX", "Аэромехико", "Aeromexico", "AMX"),
        AirlineEntry("LA", "LAN", "ЛАТАМ Эйрлайнз", "LATAM Airlines", "LAN"),
        AirlineEntry("CM", "CMP", "Копа Эйрлайнз", "Copa Airlines", "CMP"),
        AirlineEntry("AR", "ARG", "Аэросходине Аргентина", "Aerolineas Argentinas", "ARG"),
        AirlineEntry("G3", "GLO", "Гол Эйрлайнз", "Gol Linhas Aereas", "GLO"),
        AirlineEntry("QF", "QFA", "Кантас", "Qantas", "QFA"),
        AirlineEntry("NZ", "ANZ", "Эр Нью-Зиланд", "Air New Zealand", "ANZ"),
        AirlineEntry("FI", "ICE", "Айр Исланд", "Icelandair", "ICE"),
        AirlineEntry("HY", "UZB", "Узбекистон Хаво Йуллари", "Uzbekistan Airways", "UZB"),
        AirlineEntry("KC", "KZR", "Эйр Астана", "Air Astana", "KZR"),
        AirlineEntry("J2", "AHY", "Азербайджан Хава Йуллары", "AZAL", "AHY"),
        AirlineEntry("B2", "BRU", "Белавиа", "Belavia", "BRU"),
        AirlineEntry("DV", "VSV", "Скат", "SCAT Airlines", "VSV"),
    )

    private data class AirportIndex(
        val entries: List<AirportEntry>,
        val iata: Map<String, AirportEntry> = entries.filter { it.iata.isNotBlank() }
            .groupBy(AirportEntry::iata).mapNotNull { (code, matches) ->
                matches.distinctBy(AirportEntry::registryKey).singleOrNull()?.let { code to it }
            }.toMap(),
        val searchNames: Map<String, Set<String>> = entries.associate { ap ->
            ap.registryKey to (listOf(ap.iata, ap.icao, ap.ident.orEmpty(), ap.cityRu, ap.cityEn, ap.nameRu, ap.nameEn) + ap.searchKeywords)
                .map(::airportSearchText).filter(String::isNotEmpty).toSet()
        },
        val icao: Map<String, AirportEntry> = entries.filter { it.icao.isNotBlank() }
            .groupBy(AirportEntry::icao).mapNotNull { (code, matches) ->
                matches.distinctBy(AirportEntry::registryKey).singleOrNull()?.let { code to it }
            }.toMap(),
        val ident: Map<String, AirportEntry> = entries.mapNotNull { airport ->
            airport.ident?.uppercase()?.takeIf(String::isNotBlank)?.let { it to airport }
        }.groupBy({ it.first }, { it.second }).mapNotNull { (code, matches) ->
            matches.distinctBy(AirportEntry::registryKey).singleOrNull()?.let { code to it }
        }.toMap(),
    )

    @Volatile
    private var index = AirportIndex(bundledAirports)
    private val revision = MutableStateFlow(0)
    val airportRevision = revision.asStateFlow()

    val AIRPORTS: List<AirportEntry> get() = index.entries
    /** True once the whole directory is loaded, not only its first part. */
    @Volatile
    var hasImportedAirports = false
        private set
    private val timeZonesLoaded = MutableStateFlow(false)
    /** The built-in list has no time zones for some airports, so local times cannot be read before this is true. */
    val airportTimeZonesLoaded = timeZonesLoaded.asStateFlow()
    @Volatile
    private var importedAirlines = false

    val AIRLINES: List<AirlineEntry> get() = airlineIndex.entries
    val hasImportedAirlines: Boolean get() = importedAirlines

    fun isValidIata(code: String?): Boolean =
        code?.trim()?.matches(Regex("[A-Z]{3}", RegexOption.IGNORE_CASE)) == true

    fun isValidIcao(code: String?): Boolean =
        code?.trim()?.matches(Regex("[A-Z]{4}", RegexOption.IGNORE_CASE)) == true

    fun isValidAirportCode(code: String?): Boolean = isValidIata(code) || isValidIcao(code)

    @Synchronized
    fun replaceAirportData(imported: List<AirportEntry>, complete: Boolean = true) {
        val validEntries = imported
            .map {
                it.copy(
                    iata = it.iata.trim().uppercase().takeIf(::isValidIata).orEmpty(),
                    icao = it.icao.trim().uppercase().takeIf(::isValidIcao).orEmpty(),
                    ident = it.ident?.trim()?.uppercase()?.takeIf { code -> code.matches(Regex("[A-Z0-9-]{2,10}")) },
                )
            }
            .filter {
                (it.iata.isNotBlank() || it.icao.isNotBlank() || !it.ident.isNullOrBlank()) &&
                    it.lat.isFinite() && it.lat in -90.0..90.0 &&
                    it.lon.isFinite() && it.lon in -180.0..180.0 &&
                    it.cityRu.isNotBlank() && it.nameRu.isNotBlank()
            }
        if (validEntries.isEmpty()) return
        val localOverrides = bundledAirports.associateBy { it.iata.uppercase() }
        val localOverridesByIcao = bundledAirports.associateBy { it.icao.uppercase() }
        val localOverridesByIdent = bundledAirports.mapNotNull { airport ->
            airport.ident?.let { it.uppercase() to airport }
        }.toMap()
        val merged = (validEntries + bundledAirports)
            .distinctBy(AirportEntry::registryKey)
            .map { entry ->
                val local = localOverrides[entry.iata.uppercase()]?.takeIf {
                    entry.iata.isNotBlank() && (entry.icao.isBlank() || it.icao == entry.icao)
                }
                    ?: localOverridesByIcao[entry.icao.uppercase()]?.takeIf { entry.icao.isNotBlank() }
                    ?: localOverridesByIdent[entry.ident.orEmpty().uppercase()]
                if (local == null) withRussianAirportLabels(entry) else entry.copy(
                    nameRu = local.nameRu,
                    cityRu = local.cityRu,
                    cityEn = local.cityEn,
                    searchKeywords = (entry.searchKeywords + local.searchKeywords + entry.cityEn).distinct(),
                    runwaysCount = entry.runwaysCount ?: local.runwaysCount,
                    elevationMeters = entry.elevationMeters ?: local.elevationMeters,
                    timeZoneId = entry.timeZoneId ?: local.timeZoneId,
                )
            }
        index = AirportIndex(merged)
        if (complete) hasImportedAirports = true
        revision.value++
        timeZonesLoaded.value = true
    }

    private data class AirlineIndex(
        val entries: List<AirlineEntry>,
        val byIata: Map<String, AirlineEntry>,
        val byIcao: Map<String, AirlineEntry>,
        val byCallsignPrefix: Map<String, AirlineEntry>,
    )

    @Volatile
    private var airlineIndex = buildAirlineIndex(curatedAirlines)

    @Synchronized
    fun replaceAirlineData(imported: List<AirlineEntry>) {
        val validEntries = imported.map { entry ->
            entry.copy(
                iata = entry.iata.trim().uppercase(),
                icao = entry.icao.trim().uppercase().takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty(),
                callsignPrefix = entry.callsignPrefix?.trim()?.uppercase()
                    ?.takeIf { it.matches(Regex("[A-Z]{3}")) },
            )
        }.filter { entry ->
            (entry.iata.matches(Regex("[A-Z0-9]{2,3}")) || entry.icao.isNotBlank()) &&
                entry.nameEn.isNotBlank()
        }
        if (validEntries.isEmpty()) return
        airlineIndex = buildAirlineIndex(curatedAirlines + validEntries)
        importedAirlines = true
    }

    private fun buildAirlineIndex(entries: List<AirlineEntry>): AirlineIndex {
        val distinctEntries = entries.distinctBy { "${it.iata}|${it.icao}|${it.nameEn}" }
        fun indexByCode(code: (AirlineEntry) -> String): Map<String, AirlineEntry> =
            distinctEntries.filter { code(it).isNotBlank() }.groupBy { code(it).uppercase() }
                .mapNotNull { (key, matches) ->
                    val curatedMatches = matches.filter(curatedAirlines::contains)
                    val selected = when {
                        curatedMatches.size == 1 -> curatedMatches.single()
                        curatedMatches.size > 1 -> null
                        matches.size == 1 -> matches.single()
                        else -> null
                    }
                    selected?.let { key to it }
                }.toMap()
        return AirlineIndex(
            entries = distinctEntries,
            byIata = indexByCode(AirlineEntry::iata),
            byIcao = indexByCode(AirlineEntry::icao),
            byCallsignPrefix = indexByCode { it.callsignPrefix.orEmpty() },
        )
    }

    fun findAirport(code: String?, title: String? = null): AirportEntry? =
        findAirport(iataCode = code, icaoCode = null, title = title)

    /** Определяет аэропорт по точному коду или по однозначному полному названию при отсутствии кода. */
    fun findAirport(iataCode: String?, icaoCode: String?, title: String?): AirportEntry? {
        if (iataCode.isNullOrBlank() && icaoCode.isNullOrBlank() && title.isNullOrBlank()) return null
        val cleanIata = iataCode?.trim()?.uppercase()
        val cleanIcao = icaoCode?.trim()?.uppercase()
        if (!cleanIata.isNullOrBlank() && !cleanIcao.isNullOrBlank()) {
            val identity = AirportIdentityResolver.resolve(cleanIata, cleanIcao, title)
            return identity.airport?.takeIf { identity.isResolved }
                ?: OagCodeBook.airport(cleanIata)?.takeIf { it.icao == cleanIcao && index.iata[cleanIata] == null && index.icao[cleanIcao] == null }
        }
        val current = index
        if (isValidIata(cleanIata)) return current.iata[cleanIata] ?: OagCodeBook.airport(cleanIata)
        val airportByIcao = sequenceOf(cleanIcao, cleanIata)
            .filterNotNull()
            .firstOrNull(::isValidIcao)
        if (airportByIcao != null) return current.icao[airportByIcao] ?: OagCodeBook.airport(airportByIcao)
        val airportByIdent = sequenceOf(cleanIata, cleanIcao)
            .filterNotNull()
            .map(String::uppercase)
            .firstNotNullOfOrNull(current.ident::get)
        if (airportByIdent != null) return airportByIdent

        val name = title?.trim()?.takeIf(String::isNotEmpty) ?: return null
        return current.entries.singleOrNull {
            it.nameRu.equals(name, ignoreCase = true) || it.nameEn.equals(name, ignoreCase = true)
        }
    }

    private val skyLinkAmbiguousCities = setOf(
        "new york", "london", "moscow", "st petersburg", "paris", "tokyo", "milan", "rome",
        "istanbul", "chicago", "houston", "dallas", "washington", "beijing", "shanghai",
        "seoul", "stockholm", "buenos aires", "sao paulo", "bangkok", "taipei", "osaka",
        "berlin", "bucharest", "warsaw", "belo horizonte", "rio de janeiro", "mexico city",
        "toronto", "los angeles", "san francisco", "miami", "dubai", "tehran", "chengdu",
    )

    private val skyLinkCommercialSingleCities = mapOf(
        "belgrade" to "BEG",
        "podgorica" to "TGD",
        "tivat" to "TIV",
        "yuzhno sakhalinsk" to "UUS",
        "sochi" to "AER",
        "kaliningrad" to "KGD",
        "vladivostok" to "VVO",
        "ekaterinburg" to "SVX",
        "novosibirsk" to "OVB",
        "kazan" to "KZN",
        "samara" to "KUF",
        "mineralnye vody" to "MRV",
        "tbilisi" to "TBS",
        "yerevan" to "EVN",
        "baku" to "GYD",
        "almaty" to "ALA",
        "astana" to "NQZ",
        "tashkent" to "TAS",
        "dubrovnik" to "DBV",
        "split" to "SPU",
        "zagreb" to "ZAG",
        "sarajevo" to "SJJ",
        "skopje" to "SKP",
        "tirana" to "TIA",
        "sofia" to "SOF",
        "athens" to "ATH",
        "vienna" to "VIE",
        "prague" to "PRG",
        "budapest" to "BUD",
        "munich" to "MUC",
        "frankfurt" to "FRA",
        "zurich" to "ZRH",
        "geneva" to "GVA",
        "amsterdam" to "AMS",
        "lisbon" to "LIS",
        "madrid" to "MAD",
        "barcelona" to "BCN",
        "dublin" to "DUB",
        "helsinki" to "HEL",
        "copenhagen" to "CPH",
        "oslo" to "OSL",
        "doha" to "DOH",
        "singapore" to "SIN",
        "hong kong" to "HKG",
    )

    /** Однозначный поиск аэропорта по полному англоязычному названию из SkyLink (без ложного выбора города с несколькими аэропортами). */
    internal fun findAirportUnambiguousBySkyLinkTitle(rawTitle: String?): AirportEntry? {
        val raw = rawTitle?.trim()?.takeIf { it.length > 4 } ?: return null
        fun norm(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(java.util.Locale.ROOT)
            .replace('ı', 'i')
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\bsaint\\b"), "st")
            .trim()
        val noise = setOf("international", "intl", "airport", "airfield", "aerodrome", "regional", "municipal", "national", "memorial", "aeroport", "havalimani", "flughafen", "aeropuerto", "aeroporto")
        fun core(s: String): String = norm(s).split(" ").filter { it.isNotEmpty() && it !in noise }.joinToString(" ")
        val normed = norm(raw)
        val hasAirportWord = normed.split(" ").any { it in setOf("airport", "international", "intl", "airfield", "aerodrome", "aeroport", "havalimani", "flughafen", "aeropuerto", "aeroporto") }
        val cleaned = core(raw)
        if (cleaned.length < 4 || cleaned in skyLinkAmbiguousCities) return null
        findAirport(null, null, raw)?.takeIf { it.iata.isNotBlank() }?.let { return it }
        val entries = index.entries.filter { it.iata.isNotBlank() }
        // 1) Exact match against core(nameEn), core(cityEn + nameEn), or core(nameEn + cityEn)
        entries.filter { ap ->
            val nEn = core(ap.nameEn)
            val cEn = core(ap.cityEn)
            cleaned == nEn ||
                (cEn.isNotEmpty() && nEn.isNotEmpty() && (cleaned == "$cEn $nEn" || cleaned == "$nEn $cEn"))
        }.distinctBy { it.iata }.singleOrNull()?.let { return it }
        // 2) Explicit airport title matching a curated single-airport commercial city (matches Web parity before/after catalog load)
        if (hasAirportWord) {
            skyLinkCommercialSingleCities[cleaned]?.let { code ->
                findAirport(code)?.let { return it }
            }
            entries.filter { ap ->
                val cEn = core(ap.cityEn)
                cEn.length >= 4 && cleaned == cEn
            }.distinctBy { it.iata }.singleOrNull()?.let { return it }
        }
        // 3a) Distinctive airport name contained as whole words inside full title (tried BEFORE city name to avoid "Moscow"/"Petersburg" collisions)
        if (cleaned.contains(" ")) {
            val padded = " $cleaned "
            entries.filter { ap ->
                val nEn = core(ap.nameEn)
                val cEn = core(ap.cityEn)
                nEn.length >= 5 && nEn != cEn && padded.contains(" $nEn ")
            }.distinctBy { it.iata }.singleOrNull()?.let { return it }
            // 3b) Fallback: unique single-airport city contained inside explicit airport title
            if (hasAirportWord) {
                entries.filter { ap ->
                    val cEn = core(ap.cityEn)
                    cEn.length >= 5 && cEn !in skyLinkAmbiguousCities && padded.contains(" $cEn ")
                }.distinctBy { it.iata }.singleOrNull()?.let { return it }
            }
        }
        return null
    }

    /** Поиск аэропорта по названию, городу или ключевым словам (например "Шереметьево", "Сочи", "Москва"). */
    fun findAirportByTitle(title: String?): AirportEntry? {
        if (title.isNullOrBlank()) return null
        val clean = title.trim().lowercase()
        // Exact match always takes precedence over substring matching (prevents "osh" matching "oshkosh").
        AIRPORTS.firstOrNull { ap ->
            ap.nameRu.lowercase() == clean ||
                ap.cityRu.lowercase() == clean ||
                ap.nameEn.lowercase() == clean ||
                ap.cityEn.lowercase() == clean ||
                ap.iata.lowercase() == clean ||
                ap.icao.lowercase() == clean ||
                ap.ident?.lowercase() == clean ||
                ap.searchKeywords.any { it.equals(clean, ignoreCase = true) }
        }?.let { return it }
        if (clean.length < 4) return null
        return AIRPORTS.firstOrNull { ap ->
            (ap.nameRu.length >= 4 && clean.contains(ap.nameRu.lowercase())) ||
                ap.nameRu.lowercase().contains(clean)
        }
    }

    internal fun matchesMonitor(airport: AirportMonitorState, query: String): Boolean {
        val term = airportSearchText(query)
        if (term.isBlank()) return query.isBlank()
        val entry = findAirport(airport.iata, airport.icao, null)
        if (entry != null && index.searchNames[entry.registryKey].orEmpty().any { term in it }) return true
        return listOfNotNull(airport.iata, airport.icao, airport.cityName, airport.airportName)
            .any { term in airportSearchText(it) }
    }

    private val brandAccents = MutableStateFlow<Map<String, AirlineBrandAccent>>(emptyMap())
    internal val airlineBrandAccents = brandAccents.asStateFlow()

    internal fun replaceAirlineBrandAccents(entries: List<AirlineBrandAccent>) {
        val byIata = entries.groupBy(AirlineBrandAccent::iata).mapNotNull { (code, matches) ->
            matches.singleOrNull()?.let { code to it }
        }
        val byIcao = entries.groupBy(AirlineBrandAccent::icao).mapNotNull { (code, matches) ->
            matches.singleOrNull()?.let { code to it }
        }
        brandAccents.value = (byIata + byIcao).toMap()
    }

    internal fun airlineBrandColor(code: String?, accents: Map<String, AirlineBrandAccent>): Long? {
        val normalized = code?.trim()?.uppercase() ?: return null
        val airline = findAirline(normalized)
        val iata = airline?.iata?.takeIf(String::isNotBlank) ?: normalized
        // Keep the public brand accents previously curated for these carriers.
        val curated = when (iata) {
            "W4", "W6", "W9", "WZZ", "WMT", "WUK" -> 0xFFC6007E
            "FR", "RYR" -> 0xFF073590
            "TK" -> 0xFFAB1527
            "BA" -> 0xFF153D75
            else -> null
        }
        if (curated != null) return curated
        val accent = accents[normalized] ?: accents[iata] ?: return null
        val knownIcao = airline?.icao?.takeIf(String::isNotBlank)
        // An older fleet snapshot may contain a reassigned IATA code.
        if (knownIcao != null && knownIcao != accent.icao) return null
        return 0xFF000000 or accent.rgb
    }

    fun findAirline(code: String?): AirlineEntry? {
        if (code.isNullOrBlank()) return null
        val clean = code.trim().uppercase()
        val current = airlineIndex
        return current.byIata[clean] ?: current.byIcao[clean] ?: current.byCallsignPrefix[clean] ?: OagCodeBook.airline(clean)
    }

    /** Мгновенный поиск аэропорта по названию, городу, ИАТА или ИКАО. */
    fun searchAirports(query: String, standardCodesOnly: Boolean = false): List<AirportEntry> {
        val q = airportSearchText(query)
        if (q.isEmpty()) return if (query.isBlank()) AIRPORTS.take(50) else emptyList()
        val current = index
        val canonicalCode = searchText(query).uppercase()
        val exactCandidate = current.iata[canonicalCode] ?: current.icao[canonicalCode] ?: current.ident[canonicalCode]
        val exact = exactCandidate?.takeIf { !standardCodesOnly || it.lookupCode.isNotBlank() }
        val exactName = current.entries.firstOrNull { ap ->
            (!standardCodesOnly || ap.lookupCode.isNotBlank()) &&
                q in current.searchNames[ap.registryKey].orEmpty()
        }
        val matches = current.entries.asSequence()
            .filter { !standardCodesOnly || it.lookupCode.isNotBlank() }
            .filter { ap -> current.searchNames[ap.registryKey].orEmpty().any { q in it } }
            .filterNot { it.registryKey == exact?.registryKey || it.registryKey == exactName?.registryKey }
            .take(49)
            .toList()
        return (listOfNotNull(exact, exactName) + matches)
            .distinctBy(AirportEntry::registryKey)
            .take(50)
    }
}
