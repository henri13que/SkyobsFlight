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
    /** Английские пояснения по русскому тексту. */
    val en: Map<String, String> = emptyMap(),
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
internal val RU_CONSERVATIVE_CAUTION: String get() =
    tr("Важно для граждан РФ: приведённое правило относится исключительно к прямому въезду по биометрическому заграничному паспорту сроком действия 10 лет. Ряд государств не принимает небиометрические паспорта сроком действия 5 лет. При транзите через государства Шенгенской зоны и ЕС, Великобританию, США, Канаду, Австралию или Новую Зеландию, а также при самостоятельной стыковке, смене терминала или повторной регистрации багажа может потребоваться транзитная либо въездная виза даже при следовании в безвизовую страну. Рекомендуется заранее уточнить требования по всему маршруту в системе IATA Travel Centre (Timatic).", "Important for Russian citizens: this rule covers only direct entry with a 10-year biometric passport. Some countries don't accept 5-year non-biometric passports. If you transit through the Schengen area or the EU, the UK, the US, Canada, Australia or New Zealand, make a self-transfer, change terminals or re-check baggage, you may need a transit or entry visa even when your destination is visa-free. Check the requirements for the whole route in advance in the IATA Travel Centre (Timatic).")

data class VisaBenefitGuide(val title: String, val points: List<String>)

object VisaBenefits {
    private val guides: Map<String, VisaBenefitGuide> get() = mapOf(
        "SCHENGEN" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Шенгена", "What a Schengen visa / residence permit gives you"),
            points = listOf(
                tr("Свободный въезд и транзит внутри стран Шенгена (учитывайте мульти-въезд, лимит 90/180 и тип паспорта РФ 10 л. био / 5 л.).", "Free entry and transit within the Schengen countries (mind multiple entry, the 90/180 limit and the Russian passport type: 10-year biometric or 5-year)."),
                tr("Часто упрощает въезд (для действующей многократной визы / ВНЖ): Кипр, Черногория (до 30 дн.), Албания, Мексика, Босния и Герцеговина, Северная Македония.", "Often makes entry easier (with a valid multiple-entry visa or residence permit): Cyprus, Montenegro (up to 30 days), Albania, Mexico, Bosnia and Herzegovina, North Macedonia."),
                tr("ВНЖ страны Шенгена позволяет возвращаться и транзитить без отдельной ATV; по краткосрочной визе проверяйте срок действия.", "A Schengen residence permit lets you return and transit without a separate ATV. With a short-stay visa, check that it is still valid."),
            ),
        ),
        "US" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ США", "What a US visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и любой транзит через США (без визы транзита в США нет).", "Entry and any transit through the US (there is no visa-free transit in the US)."),
                tr("По действующей многократной визе / грин-карте часто доступен безвизовый въезд: Черногория (до 30 дн. — критично после отмены безвиза с 01.11.2026!), Албания (до 90 дн., если виза уже использована), Мексика (до 180 дн.), Коста-Рика, Панама, Колумбия, Филиппины (до 14 дн.), Северная Македония.", "A valid multiple-entry visa or green card often gives visa-free entry: Montenegro (up to 30 days, vital now that visa-free entry ended on 01.11.2026), Albania (up to 90 days if the visa has already been used), Mexico (up to 180 days), Costa Rica, Panama, Colombia, the Philippines (up to 14 days), North Macedonia."),
                tr("Транзит: освобождает от британской DATV при едином airside-билете через UK и подходит для VFTF в Сингапуре (до 96 ч).", "Transit: exempts you from the UK DATV on a single airside ticket through the UK, and qualifies for VFTF in Singapore (up to 96 h)."),
                tr("По Аланье (Турция): для граждан РФ въезд в Турцию до 60 дн. уже безвизовый по паспорту; виза США полезна на сложных стыковках.", "For Alanya (Türkiye): Russian citizens can already enter Türkiye visa-free for up to 60 days; a US visa helps with difficult connections."),
            ),
        ),
        "GB" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Великобритании", "What a UK visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и транзит через Великобританию (включая смену аэропорта LHR ↔ LGW ↔ STN).", "Entry to and transit through the UK (including an airport change LHR ↔ LGW ↔ STN)."),
                tr("Часто упрощает въезд (для действующей мульти-визы / ВНЖ): Албания, Черногория (до 30 дн.), Мексика, Северная Македония, Босния и Герцеговина, Ирландия (только при соблюдении условий UK-программы).", "Often makes entry easier (with a valid multiple-entry visa or residence permit): Albania, Montenegro (up to 30 days), Mexico, North Macedonia, Bosnia and Herzegovina, Ireland (only under the conditions of the UK scheme)."),
                tr("Подходит для транзита VFTF в Сингапуре (до 96 ч).", "Qualifies for VFTF transit in Singapore (up to 96 h)."),
            ),
        ),
        "CA" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Канады", "What a Canadian visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и любой транзит через Канаду.", "Entry to and any transit through Canada."),
                tr("Часто упрощает въезд: Мексика, Коста-Рика, Панама, Албания, Черногория (до 30 дн.), Филиппины (до 14 дн.), Северная Македония, Южная Корея (транзит при соблюдении условий).", "Often makes entry easier: Mexico, Costa Rica, Panama, Albania, Montenegro (up to 30 days), the Philippines (up to 14 days), North Macedonia, South Korea (transit, under conditions)."),
                tr("Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).", "Transit: exempts you from the UK DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h)."),
            ),
        ),
        "JP" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Японии", "What a Japanese visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и транзит через Японию (включая смену аэропорта HND ↔ NRT).", "Entry to and transit through Japan (including an airport change HND ↔ NRT)."),
                tr("Часто упрощает въезд (проверяйте для однократной/мульти): Мексика, Филиппины (до 14 дн.), Албания, Черногория.", "Often makes entry easier (check single or multiple entry): Mexico, the Philippines (up to 14 days), Albania, Montenegro."),
                tr("Подходит для транзита VFTF в Сингапуре (до 96 ч).", "Qualifies for VFTF transit in Singapore (up to 96 h)."),
            ),
        ),
        "AU" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Австралии", "What an Australian visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и любой транзит через Австралию (без визы airside-транзита нет).", "Entry to and any transit through Australia (there is no visa-free airside transit)."),
                tr("Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).", "Transit: exempts you from the UK DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h)."),
            ),
        ),
        "NZ" to VisaBenefitGuide(
            title = tr("Что даёт виза / ВНЖ Новой Зеландии", "What a New Zealand visa / residence permit gives you"),
            points = listOf(
                tr("Въезд и любой транзит через Новую Зеландию (без визы airside-транзита нет).", "Entry to and any transit through New Zealand (there is no visa-free airside transit)."),
                tr("Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).", "Transit: exempts you from the UK DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h)."),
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
            return VisaEvaluation(VisaCheckLevel.OK, tr("Внутр. / гражданин", "Domestic / citizen"), tr("Гражданин страны назначения.", "Citizen of the destination country."), iataUrl = iataUrl)
        }
        if (p.citizenships.any { it in schengen } && dst in schengen) {
            return VisaEvaluation(VisaCheckLevel.OK, tr("Шенген · свободно", "Schengen · free entry"), tr("Свободный въезд внутри Шенгена.", "Free entry within Schengen."), iataUrl = iataUrl)
        }

        val isRu = "RU" in p.citizenships
        val rule = if (isRu) catalog.rules["RU->$dst"] else null
        if (rule == null) {
            return VisaEvaluation(
                level = VisaCheckLevel.WARN,
                badge = tr("Проверьте визу", "Check the visa"),
                detail = tr("Нет офлайн-правила для ${p.citizenships.joinToString("/")} → $dst. Сверьте в IATA Travel Centre.", "No offline rule for ${p.citizenships.joinToString("/")} → $dst. Check in the IATA Travel Centre."),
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
                tr("Внимание: указан 5-летний небиометрический паспорт РФ — эта страна НЕ ПРИНИМАЕТ его для въезда и транзита!", "Warning: you have a 5-year non-biometric Russian passport. This country DOES NOT ACCEPT it for entry or transit!")
            } else {
                tr("Внимание: указан 5-летний небиометрический паспорт РФ — ряд стран ЕС/Шенгена не принимает его для въезда и транзита!", "Warning: you have a 5-year non-biometric Russian passport. Some EU/Schengen countries don't accept it for entry or transit!")
            }
        }
        if (rule.electronicForms.isNotEmpty()) {
            extra += tr("Обязательные электронные формы: ${rule.electronicForms.joinToString(", ")}.", "Required online forms: ${rule.electronicForms.joinToString(", ")}.")
        }
        if (stale) extra += (rule.verifiedAt ?: tr("давно", "long ago")).let {
            tr("Правило проверено $it (> 6 мес. назад) — сверьте в IATA.", "Rule last checked: $it (over 6 months ago). Check with IATA.")
        }
        catalogNote(catalog, rule.passportTypeNote)?.let(extra::add)
        expiryWarning?.second?.let(extra::add)

        if (rule.entry == "domestic") {
            return VisaEvaluation(VisaCheckLevel.OK, tr("Внутренний рейс", "Domestic flight"), catalogNote(catalog, rule.notesRu) ?: tr("Внутренний рейс.", "Domestic flight."), sourceUrl = rule.sourceUrl ?: iataUrl, iataUrl = iataUrl)
        }

        var level = VisaCheckLevel.WARN
        var badge = tr("Проверьте визу", "Check the visa")
        when (rule.entry) {
            "visa_free" -> {
                if (rule.confidence == "high" && !stale && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.OK
                    badge = rule.maxStayDays?.let { tr("Без визы до $it дн.", "Visa-free up to $it days") } ?: tr("Без визы", "Visa-free")
                } else {
                    level = VisaCheckLevel.WARN
                    badge = rule.maxStayDays?.let { tr("Без визы до $it дн.*", "Visa-free up to $it days*") } ?: tr("Без визы · проверьте", "Visa-free · check")
                }
            }
            "voa" -> {
                level = VisaCheckLevel.WARN
                badge = tr("Виза по прилёту", "Visa on arrival")
            }
            "evisa" -> {
                if (hasMatchingVisa && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.WARN
                    badge = tr("По вашей визе*", "With your visa*")
                    extra.add(0, tr("В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и условие предварительного использования.", "Your profile lists a suitable visa. Double-check its validity, the number of entries and whether it must have been used before."))
                } else {
                    level = VisaCheckLevel.WARN
                    badge = tr("Нужна e-Visa / ETA", "e-Visa / ETA needed")
                }
            }
            "caution" -> {
                level = VisaCheckLevel.WARN
                badge = tr("Условия · Timatic", "Conditions · Timatic")
            }
            "visa_required" -> {
                if (hasMatchingVisa && !fiveYrSchengenRisk) {
                    level = VisaCheckLevel.WARN
                    badge = tr("По вашей визе*", "With your visa*")
                    extra.add(0, tr("В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и тип паспорта.", "Your profile lists a suitable visa. Double-check its validity, the number of entries and the passport type."))
                } else {
                    level = VisaCheckLevel.ERROR
                    badge = if (rule.schengen) tr("Нужна виза Шенген", "Schengen visa needed") else tr("Нужна виза", "Visa needed")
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
            detail = (listOf(catalogNote(catalog, rule.notesRu) ?: CHECK_CONDITIONS) + extra).joinToString(" "),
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
            warnings += tr("Две остановки в Шенгене = внутренний шенгенский рейс. Без действующей визы Шенген посадка невозможна.", "Two stops in Schengen mean an internal Schengen flight. You can't board without a valid Schengen visa.")
        }
        if (hub == "ES" && "SCHENGEN" !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += tr("Испания (ES): с 12 июля 2025 года для обычных паспортов РФ обязательна аэропортовая транзитная виза (ATV/TAP) даже по единому билету без выхода из транзитной зоны (MAD/BCN).", "Spain (ES): since 12 July 2025, ordinary Russian passports need an airport transit visa (ATV/TAP), even on a single ticket without leaving the transit area (MAD/BCN).")
        }
        if (hub == "FR" && "SCHENGEN" !in p.visas && fromA in setOf("AM", "AZ", "GE", "BY", "MD", "UA", "TR", "EG")) {
            level = VisaCheckLevel.ERROR
            warnings += tr("Франция (FR): при вылете из $fromA для граждан РФ обязательна французская ATV даже для airside-транзита.", "France (FR): when flying from $fromA, Russian citizens need a French ATV even for airside transit.")
        }
        if (hub in schengen && "SCHENGEN" !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += tr("Транзит через Шенген ($hub): высок риск отказа в посадке без визы / ATV — проверьте правила аэропорта ${prevToAirport.orEmpty()}.", "Transit through Schengen ($hub): high risk of denied boarding without a visa / ATV. Check the rules for ${prevToAirport.orEmpty()} airport.")
            val hubCode = prevToAirport?.trim()?.uppercase().orEmpty()
            val hubInfo = catalog.transitHubs[hubCode]
            if (hubInfo != null) {
                val riskLbl = when (hubInfo.risk) {
                    "blocked" -> tr("Отказ гарантирован без ATV/визы", "Boarding will be denied without an ATV/visa")
                    "high" -> tr("Высокий риск отказа на стойке", "High risk of refusal at check-in")
                    else -> tr("Средний риск перестраховки", "Medium risk of an overcautious refusal")
                }
                val parts = mutableListOf(riskLbl)
                if (hubInfo.nightClosure.isNotBlank()) parts += tr("ночное закрытие", "night closure") + ": " + (catalogNote(catalog, hubInfo.nightClosure) ?: hubInfo.nightClosure)
                if (hubInfo.problemCarriers.isNotEmpty()) parts += tr("риск а/к", "airlines at risk") + ": ${hubInfo.problemCarriers.joinToString(", ")}"
                warnings += "$hubCode: ${parts.joinToString(" · ")}. ${catalogNote(catalog, hubInfo.noteRu).orEmpty()}".trim()
                if (p.ruPassportType == RuPassportType.NON_BIOMETRIC && hubInfo.rejects5y) {
                    warnings += tr("Аэропорт $hubCode НЕ принимает 5-летний небиометрический паспорт РФ даже для транзита!", "$hubCode airport DOES NOT accept a 5-year non-biometric Russian passport, even for transit!")
                }
            } else if (p.ruPassportType == RuPassportType.NON_BIOMETRIC) {
                warnings += tr("Указан 5-летний паспорт РФ — многие страны ЕС не принимают его даже для транзита.", "You have a 5-year Russian passport. Many EU countries don't accept it, even for transit.")
            }
        }
        if (hub in setOf("US", "CA", "AU", "NZ") && hub !in p.visas) {
            level = VisaCheckLevel.ERROR
            warnings += tr("Транзит через $hub: безвизового airside-транзита для РФ нет — нужна виза.", "Transit through $hub: there is no visa-free airside transit for Russian citizens, so you need a visa.")
        }
        if (hub == "GB" && "GB" !in p.visas && setOf("US", "CA", "AU", "NZ").none { it in p.visas }) {
            level = VisaCheckLevel.ERROR
            warnings += tr("Транзит через Великобританию (GB): может требоваться DATV или полная виза.", "Transit through the UK (GB): a DATV or a full visa may be needed.")
        }
        if (hub == "CN") {
            warnings += tr("Транзит через Китай (CN): безвизовый режим 24/240 ч только в третью страну (${fromA.ifBlank { "?" }} → CN → ${toB.ifBlank { "?" }}) и в разрешённых портах.", "Transit through China (CN): the 24/240 h visa-free scheme works only to a third country (${fromA.ifBlank { "?" }} → CN → ${toB.ifBlank { "?" }}) and at approved ports.")
        }
        if (hub == "SG") {
            warnings += tr("Транзит через Сингапур (SG): VFTF до 96 ч работает только по строгому списку виз и единому вылету дальше.", "Transit through Singapore (SG): VFTF for up to 96 h works only with visas on a strict list and a confirmed onward flight.")
        }
        if (!prevToAirport.isNullOrBlank() && !nextFromAirport.isNullOrBlank() && !prevToAirport.equals(nextFromAirport, true)) {
            warnings += tr("Смена аэропорта ($prevToAirport → $nextFromAirport): потребуется выход через границу и виза страны пересадки ($hub), если нет безвизового въезда.", "Airport change ($prevToAirport → $nextFromAirport): you will have to cross the border and need a visa for the transfer country ($hub) unless you can enter visa-free.")
        }

        val rule = catalog.rules["RU->$hub"]
        if (warnings.isEmpty()) {
            if (rule?.entry == "visa_free" || rule?.entry == "voa") {
                if (rule.landsideNotes.isNullOrBlank()) return null
                val land = catalogNote(catalog, rule.landsideNotes) ?: CHECK_CONDITIONS
                return VisaEvaluation(VisaCheckLevel.WARN, tr("Стыковка $hub", "Connection $hub"), tr("Проверка стыковки ($hub): $land", "Connection check ($hub): $land"), iataUrl = catalog.iataUrl.ifBlank { IATA_TIMATIC_URL })
            }
            return null
        }
        warnings += tr("При самостоятельной пересадке (self-transfer / повторная сдача багажа) потребуется выход через границу.", "A self-transfer (re-checking baggage) means crossing the border.")
        return VisaEvaluation(
            level = level,
            badge = tr("Виза на пересадке ($hub)", "Transfer visa ($hub)"),
            detail = warnings.joinToString(" "),
            iataUrl = catalog.iataUrl.ifBlank { IATA_TIMATIC_URL },
        )
    }

    /** Пояснение из visa-rules.json на языке приложения. Если перевода нет, на английском идёт ссылка на Timatic. */
    private fun catalogNote(catalog: VisaRulesCatalog, note: String?): String? =
        note?.takeIf { it.isNotBlank() }?.let { if (englishUi()) catalog.en[it] else it }
    private val CHECK_CONDITIONS: String
        get() = tr("Проверьте полные условия в IATA Travel Centre.", "Check the full conditions in the IATA Travel Centre.")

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
            daysLeft < 0 -> VisaCheckLevel.ERROR to tr("Паспорт истекает до даты рейса ($expiryMonth).", "The passport expires before the flight date ($expiryMonth).")
            minMonths > 0 && monthsLeft < minMonths -> VisaCheckLevel.ERROR to tr("Запас срока паспорта меньше требуемых $minMonths мес. (до $expiryMonth).", "The passport is valid for less than the required $minMonths months (until $expiryMonth).")
            monthsLeft < 6 -> VisaCheckLevel.WARN to tr("До окончания паспорта менее 6 мес. ($expiryMonth) — проверьте требования страны.", "The passport expires in less than 6 months ($expiryMonth). Check the country's requirements.")
            else -> null
        }
    }
}
