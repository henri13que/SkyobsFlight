package com.skyguard.flight

import android.content.Context
import androidx.annotation.Keep
import com.google.gson.Gson
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

enum class RuPassportType {
    UNKNOWN,
    BIOMETRIC,
    NON_BIOMETRIC,
}

enum class VisaCheckLevel {
    OK,
    WARN,
    ERROR,
}

@Keep
data class DocsProfile(
    val citizenships: Set<String> = setOf("RU"),
    val ruPassportType: RuPassportType = RuPassportType.UNKNOWN,
    val expiryMonth: String = "",
    val visas: Set<String> = emptySet(),
    val enabled: Boolean = false,
) {
    fun normalized(): DocsProfile {
        val cits = citizenships.map { it.trim().uppercase() }.filter { it.length == 2 && it.all(Char::isLetter) }.toSet()
        return copy(
            citizenships = cits.ifEmpty { setOf("RU") },
            visas = visas.map { it.trim().uppercase() }.filter(String::isNotBlank).toSet(),
            expiryMonth = expiryMonth.takeIf { it.matches(Regex("""\d{4}-\d{2}""")) }.orEmpty(),
        )
    }
}

@Keep
data class VisaRuleEntry(
    val entry: String = "caution",
    val maxStayDays: Int? = null,
    val passportMonthsMin: Int = 0,
    val passportMonthsFrom: String? = null,
    val acceptsNonBiometric5yEntry: Boolean? = null,
    val acceptsNonBiometric5yTransit: Boolean? = null,
    val transitAirside: String? = null,
    val schengen: Boolean = false,
    val exemptByVisas: List<String> = emptyList(),
    val electronicForms: List<String> = emptyList(),
    val passportTypeNote: String? = null,
    val landsideNotes: String? = null,
    val notesRu: String? = null,
    val confidence: String = "caution",
    val verifiedAt: String? = null,
    val sourceUrl: String? = null,
)

@Keep
data class TransitHubRisk(
    val country: String = "",
    val risk: String = "high",
    val atvRequired: Boolean = false,
    val atvOrigins: List<String> = emptyList(),
    val nightClosure: String = "",
    val rejects5y: Boolean = false,
    val problemCarriers: List<String> = emptyList(),
    val noteRu: String = "",
)

@Keep
data class VisaRulesCatalog(
    val schemaVersion: Int = 1,
    val updatedAt: String = "",
    val disclaimerRu: String = "",
    val iataUrl: String = IATA_TIMATIC_URL,
    val schengenCountries: List<String> = emptyList(),
    val rules: Map<String, VisaRuleEntry> = emptyMap(),
    val transitHubs: Map<String, TransitHubRisk> = emptyMap(),
)

data class VisaEvaluation(
    val level: VisaCheckLevel,
    val badge: String,
    val detail: String,
    val caution: String = "",
    val stale: Boolean = false,
    val sourceUrl: String = IATA_TIMATIC_URL,
    val iataUrl: String = IATA_TIMATIC_URL,
)

const val IATA_TIMATIC_URL = "https://www.iatatravelcentre.com/"
const val RU_CONSERVATIVE_CAUTION =
    "Важно для граждан РФ: приведённое правило относится исключительно к прямому въезду по биометрическому заграничному паспорту сроком действия 10 лет. Ряд государств не принимает небиометрические паспорта сроком действия 5 лет. При транзите через государства Шенгенской зоны и ЕС, Великобританию, США, Канаду, Австралию или Новую Зеландию, а также при самостоятельной стыковке, смене терминала или повторной регистрации багажа может потребоваться транзитная либо въездная виза даже при следовании в безвизовую страну. Рекомендуется заранее уточнить требования по всему маршруту в системе IATA Travel Centre (Timatic)."

data class VisaBenefitGuide(val title: String, val points: List<String>)

object VisaBenefits {
    private val guides = mapOf(
        "SCHENGEN" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Шенгена",
            points = listOf(
                "Свободный въезд и транзит внутри стран Шенгена (учитывайте мульти-въезд, лимит 90/180 и тип паспорта РФ 10 л. био / 5 л.).",
                "Часто упрощает въезд (для действующей многократной визы / ВНЖ): Кипр, Черногория (до 30 дн.), Албания, Мексика, Босния и Герцеговина, Северная Македония.",
                "ВНЖ страны Шенгена позволяет возвращаться и транзитить без отдельной ATV; по краткосрочной визе проверяйте срок действия.",
            ),
        ),
        "US" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ США",
            points = listOf(
                "Въезд и любой транзит через США (без визы транзита в США нет).",
                "По действующей многократной визе / грин-карте часто доступен безвизовый въезд: Черногория (до 30 дн. — критично после отмены безвиза с 01.11.2026!), Албания (до 90 дн., если виза уже использована), Мексика (до 180 дн.), Коста-Рика, Панама, Колумбия, Филиппины (до 14 дн.), Северная Македония.",
                "Транзит: освобождает от британской DATV при едином airside-билете через UK и подходит для VFTF в Сингапуре (до 96 ч).",
                "По Аланье (Турция): для граждан РФ въезд в Турцию до 60 дн. уже безвизовый по паспорту; виза США полезна на сложных стыковках.",
            ),
        ),
        "GB" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Великобритании",
            points = listOf(
                "Въезд и транзит через Великобританию (включая смену аэропорта LHR ↔ LGW ↔ STN).",
                "Часто упрощает въезд (для действующей мульти-визы / ВНЖ): Албания, Черногория (до 30 дн.), Мексика, Северная Македония, Босния и Герцеговина, Ирландия (только при соблюдении условий UK-программы).",
                "Подходит для транзита VFTF в Сингапуре (до 96 ч).",
            ),
        ),
        "CA" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Канады",
            points = listOf(
                "Въезд и любой транзит через Канаду.",
                "Часто упрощает въезд: Мексика, Коста-Рика, Панама, Албания, Черногория (до 30 дн.), Филиппины (до 14 дн.), Северная Македония, Южная Корея (транзит при соблюдении условий).",
                "Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).",
            ),
        ),
        "JP" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Японии",
            points = listOf(
                "Въезд и транзит через Японию (включая смену аэропорта HND ↔ NRT).",
                "Часто упрощает въезд (проверяйте для однократной/мульти): Мексика, Филиппины (до 14 дн.), Албания, Черногория.",
                "Подходит для транзита VFTF в Сингапуре (до 96 ч).",
            ),
        ),
        "AU" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Австралии",
            points = listOf(
                "Въезд и любой транзит через Австралию (без визы airside-транзита нет).",
                "Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).",
            ),
        ),
        "NZ" to VisaBenefitGuide(
            title = "Что даёт виза / ВНЖ Новой Зеландии",
            points = listOf(
                "Въезд и любой транзит через Новую Зеландию (без визы airside-транзита нет).",
                "Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).",
            ),
        ),
    )

    fun forCode(code: String?): VisaBenefitGuide? = guides[code?.trim()?.uppercase()]
}

object VisaRules {
    private val defaultSchengen = setOf(
        "FR", "DE", "NL", "ES", "IT", "GR", "AT", "CH", "PT", "FI", "NO", "SE", "IS", "PL", "CZ", "HU", "HR", "BG", "RO",
    )

    @Volatile
    private var cached: VisaRulesCatalog? = null

    fun parseJson(json: String): VisaRulesCatalog =
        Gson().fromJson(json, VisaRulesCatalog::class.java) ?: VisaRulesCatalog()

    fun load(context: Context): VisaRulesCatalog {
        cached?.let { return it }
        val loaded = runCatching {
            context.assets.open("visa-rules.json").bufferedReader(Charsets.UTF_8).use { parseJson(it.readText()) }
        }.getOrElse { VisaRulesCatalog() }
        cached = loaded
        return loaded
    }

    fun evaluateDestination(
        profile: DocsProfile,
        destCountryIso2: String?,
        flightDateIso: String? = null,
        catalog: VisaRulesCatalog,
        today: LocalDate = LocalDate.now(ZoneOffset.UTC),
    ): VisaEvaluation? {
        val dst = destCountryIso2?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: return null
        val p = profile.normalized()
        val schengen = catalog.schengenCountries.map { it.uppercase() }.toSet().ifEmpty { defaultSchengen }
        val iataUrl = catalog.iataUrl.ifBlank { IATA_TIMATIC_URL }

        if (dst in p.citizenships) {
            return VisaEvaluation(VisaCheckLevel.OK, "Внутр. / гражданин", "Гражданин страны назначения.", iataUrl = iataUrl)
        }
        if (p.citizenships.any { it in schengen } && dst in schengen) {
            return VisaEvaluation(VisaCheckLevel.OK, "Шенген · свободно", "Свободный въезд внутри Шенгена.", iataUrl = iataUrl)
        }

        val isRu = "RU" in p.citizenships
        val rule = if (isRu) catalog.rules["RU->$dst"] else null
        if (rule == null) {
            return VisaEvaluation(
                level = VisaCheckLevel.WARN,
                badge = "Проверьте визу",
                detail = "Нет офлайн-правила для ${p.citizenships.joinToString("/")} → $dst. Сверьте в IATA Travel Centre.",
                caution = if (isRu) RU_CONSERVATIVE_CAUTION else "",
                sourceUrl = iataUrl,
                iataUrl = iataUrl,
            )
        }

        val stale = isStale(rule.verifiedAt, today)
        val expiryWarning = checkExpiry(p.expiryMonth, flightDateIso, rule.passportMonthsMin, today)
        val hasMatchingVisa = rule.exemptByVisas.any { it.uppercase() in p.visas } || dst in p.visas
        val fiveYrSchengenRisk = (rule.schengen || rule.acceptsNonBiometric5yEntry == false) && p.ruPassportType == RuPassportType.NON_BIOMETRIC

        val extra = mutableListOf<String>()
        if (fiveYrSchengenRisk) {
            extra += if (rule.acceptsNonBiometric5yEntry == false) {
                "Внимание: указан 5-летний небиометрический паспорт РФ — эта страна НЕ ПРИНИМАЕТ его для въезда и транзита!"
            } else {
                "Внимание: указан 5-летний небиометрический паспорт РФ — ряд стран ЕС/Шенгена не принимает его для въезда и транзита!"
            }
        }
        if (rule.electronicForms.isNotEmpty()) {
            extra += "Обязательные электронные формы: ${rule.electronicForms.joinToString(", ")}."
        }
        if (stale) extra += "Правило проверено ${rule.verifiedAt ?: "давно"} (> 6 мес. назад) — сверьте в IATA."
        rule.passportTypeNote?.takeIf(String::isNotBlank)?.let(extra::add)
        expiryWarning?.second?.let(extra::add)

        if (rule.entry == "domestic") {
            return VisaEvaluation(VisaCheckLevel.OK, "Внутренний рейс", rule.notesRu ?: "Внутренний рейс.", sourceUrl = rule.sourceUrl ?: iataUrl, iataUrl = iataUrl)
        }

        var level = VisaCheckLevel.WARN
        var badge = "Проверьте визу"
        when (rule.entry) {
            "visa_free" -> {
                if (rule.confidence == "high" && !stale && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.OK
                    badge = rule.maxStayDays?.let { "Без визы до $it дн." } ?: "Без визы"
                } else {
                    level = VisaCheckLevel.WARN
                    badge = rule.maxStayDays?.let { "Без визы до $it дн.*" } ?: "Без визы · проверьте"
                }
            }
            "voa" -> {
                level = VisaCheckLevel.WARN
                badge = "Виза по прилёту"
            }
            "evisa" -> {
                if (hasMatchingVisa && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.WARN
                    badge = "По вашей визе*"
                    extra.add(0, "В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и условие предварительного использования.")
                } else {
                    level = VisaCheckLevel.WARN
                    badge = "Нужна e-Visa / ETA"
                }
            }
            "caution" -> {
                level = VisaCheckLevel.WARN
                badge = "Условия · Timatic"
            }
            "visa_required" -> {
                if (hasMatchingVisa && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.WARN
                    badge = "По вашей визе*"
                    extra.add(0, "В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и тип паспорта.")
                } else {
                    level = VisaCheckLevel.ERROR
                    badge = if (rule.schengen) "Нужна виза Шенген" else "Нужна виза"
                }
            }
        }

        if (expiryWarning?.first == VisaCheckLevel.ERROR || fiveYrSchengenRisk) {
            level = VisaCheckLevel.ERROR
        } else if (expiryWarning?.first == VisaCheckLevel.WARN && level == VisaCheckLevel.OK) {
            level = VisaCheckLevel.WARN
        }

        return VisaEvaluation(
            level = level,
            badge = badge,
            detail = (listOfNotNull(rule.notesRu) + extra).joinToString(" "),
            caution = if (isRu) RU_CONSERVATIVE_CAUTION else "",
            stale = stale,
            sourceUrl = rule.sourceUrl ?: iataUrl,
            iataUrl = iataUrl,
        )
    }

    fun evaluateTransit(
        profile: DocsProfile,
        prevFromCountry: String?,
        prevToAirport: String?,
        prevToCountry: String?,
        nextFromAirport: String?,
        nextFromCountry: String?,
        nextToCountry: String?,
        catalog: VisaRulesCatalog,
    ): VisaEvaluation? {
        val p = profile.normalized()
        if ("RU" !in p.citizenships) return null
        val schengen = catalog.schengenCountries.map { it.uppercase() }.toSet().ifEmpty { defaultSchengen }
        val fromA = prevFromCountry?.uppercase().orEmpty()
        val toA = prevToCountry?.uppercase().orEmpty()
        val fromB = nextFromCountry?.uppercase().orEmpty()
        val toB = nextToCountry?.uppercase().orEmpty()
        val hub = toA.ifBlank { fromB }
        if (hub.length != 2 || hub == "RU" || hub in p.citizenships) return null

        val warnings = mutableListOf<String>()
        var level = VisaCheckLevel.WARN

        if (((fromA in schengen && toA in schengen) || (fromB in schengen && toB in schengen)) && "SCHENGEN" !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += "Две остановки в Шенгене = внутренний шенгенский рейс. Без действующей визы Шенген посадка невозможна."
        }
        if (hub == "ES" && "SCHENGEN" !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += "Испания (ES): с 12 июля 2025 года для обычных паспортов РФ обязательна аэропортовая транзитная виза (ATV/TAP) даже по единому билету без выхода из транзитной зоны (MAD/BCN)."
        }
        if (hub == "FR" && "SCHENGEN" !in p.visas && fromA in setOf("AM", "AZ", "GE", "BY", "MD", "UA", "TR", "EG")) {
            level = VisaCheckLevel.ERROR
            warnings += "Франция (FR): при вылете из $fromA для граждан РФ обязательна французская ATV даже для airside-транзита."
        }
        if (hub in schengen && "SCHENGEN" !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += "Транзит через Шенген ($hub): высок риск отказа в посадке без визы / ATV — проверьте правила аэропорта ${prevToAirport.orEmpty()}."
            val hubCode = prevToAirport?.trim()?.uppercase().orEmpty()
            val hubInfo = catalog.transitHubs[hubCode]
            if (hubInfo != null) {
                val riskLbl = when (hubInfo.risk) {
                    "blocked" -> "Отказ гарантирован без ATV/визы"
                    "high" -> "Высокий риск отказа на стойке"
                    else -> "Средний риск перестраховки"
                }
                val parts = mutableListOf(riskLbl)
                if (hubInfo.nightClosure.isNotBlank()) parts += "ночное закрытие: ${hubInfo.nightClosure}"
                if (hubInfo.problemCarriers.isNotEmpty()) parts += "риск а/к: ${hubInfo.problemCarriers.joinToString(", ")}"
                warnings += "$hubCode: ${parts.joinToString(" · ")}. ${hubInfo.noteRu}".trim()
                if (p.ruPassportType == RuPassportType.NON_BIOMETRIC && hubInfo.rejects5y) {
                    warnings += "Аэропорт $hubCode НЕ принимает 5-летний небиометрический паспорт РФ даже для транзита!"
                }
            } else if (p.ruPassportType == RuPassportType.NON_BIOMETRIC) {
                warnings += "Указан 5-летний паспорт РФ — многие страны ЕС не принимают его даже для транзита."
            }
        }
        if (hub in setOf("US", "CA", "AU", "NZ") && hub !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += "Транзит через $hub: безвизового airside-транзита для РФ нет — нужна виза."
        }
        if (hub == "GB" && "GB" !in p.visas && setOf("US", "CA", "AU", "NZ").none { it in p.visas }) {
            level = VisaCheckLevel.ERROR
            warnings += "Транзит через Великобританию (GB): может требоваться DATV или полная виза."
        }
        if (hub == "CN") {
            warnings += "Транзит через Китай (CN): безвизовый режим 24/240 ч только в третью страну (${fromA.ifBlank { "?" }} → CN → ${toB.ifBlank { "?" }}) и в разрешённых портах."
        }
        if (hub == "SG") {
            warnings += "Транзит через Сингапур (SG): VFTF до 96 ч работает только по строгому списку виз и единому вылету дальше."
        }
        if (!prevToAirport.isNullOrBlank() && !nextFromAirport.isNullOrBlank() && !prevToAirport.equals(nextFromAirport, true)) {
            warnings += "Смена аэропорта ($prevToAirport → $nextFromAirport): потребуется выход через границу и виза страны пересадки ($hub), если нет безвизового въезда."
        }

        val rule = catalog.rules["RU->$hub"]
        if (warnings.isEmpty()) {
            if (rule?.entry == "visa_free" || rule?.entry == "voa") {
                val land = rule.landsideNotes?.takeIf(String::isNotBlank) ?: return null
                return VisaEvaluation(VisaCheckLevel.WARN, "Стыковка $hub", "Проверка стыковки ($hub): $land", iataUrl = catalog.iataUrl.ifBlank { IATA_TIMATIC_URL })
            }
            return null
        }
        warnings += "При самостоятельной пересадке (self-transfer / повторная сдача багажа) потребуется выход через границу."
        return VisaEvaluation(
            level = level,
            badge = "Виза на пересадке ($hub)",
            detail = warnings.joinToString(" "),
            iataUrl = catalog.iataUrl.ifBlank { IATA_TIMATIC_URL },
        )
    }

    private fun isStale(verifiedAt: String?, today: LocalDate): Boolean {
        val date = verifiedAt?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return true
        return ChronoUnit.DAYS.between(date, today) > 180
    }

    private fun checkExpiry(
        expiryMonth: String,
        flightDateIso: String?,
        minMonths: Int,
        today: LocalDate,
    ): Pair<VisaCheckLevel, String>? {
        if (expiryMonth.isBlank()) return null
        val ym = runCatching { YearMonth.parse(expiryMonth) }.getOrNull() ?: return null
        val expDate = ym.atEndOfMonth()
        val refDate = flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val daysLeft = ChronoUnit.DAYS.between(refDate, expDate)
        val monthsLeft = daysLeft / 30.4375
        return when {
            daysLeft < 0 -> VisaCheckLevel.ERROR to "Паспорт истекает до даты рейса ($expiryMonth)."
            minMonths > 0 && monthsLeft < minMonths -> VisaCheckLevel.ERROR to "Запас срока паспорта меньше требуемых $minMonths мес. (до $expiryMonth)."
            monthsLeft < 6 -> VisaCheckLevel.WARN to "До окончания паспорта менее 6 мес. ($expiryMonth) — проверьте требования страны."
            else -> null
        }
    }
}
