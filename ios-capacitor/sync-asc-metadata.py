"""Idempotent App Store Connect REST API v1 metadata & TestFlight sync for SkyObs iOS.

Primary storefront locale: en-US.
Supported App Store Connect storefront localizations: en-US, ru, de-DE, es-ES, hr.
(In-app UI additionally supports bs, sr-Latn, sr, cnr-Latn, cnr-Cyrl — 10 locales total.)

Never prints credentials, private keys, or tokens.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

BUNDLE_ID = "com.skyobs.flight"
PRIMARY_LOCALE = "en-US"
STORE_LOCALES = ("en-US", "ru", "de-DE", "es-ES", "hr")
PRIVACY_URL = "https://skyobs.fly/privacy.html"
SITE_URL = "https://skyobs.fly/"
FEEDBACK_EMAIL = "support@skyobs.fly"

# App Info Localizations (name <= 30, subtitle <= 30)
APP_INFO_LOCALIZATIONS: dict[str, dict[str, str]] = {
    "en-US": {
        "name": "SkyObs: Flights & Passes",
        "subtitle": "Flight tracker & trip wallet",
        "privacyPolicyUrl": PRIVACY_URL,
    },
    "ru": {
        "name": "SkyObs: рейсы и посадочные",
        "subtitle": "Рейсы, талоны и брони офлайн",
        "privacyPolicyUrl": PRIVACY_URL,
    },
    "de-DE": {
        "name": "SkyObs: Flüge & Bordkarten",
        "subtitle": "Flugtracker & Reise-Wallet",
        "privacyPolicyUrl": PRIVACY_URL,
    },
    "es-ES": {
        "name": "SkyObs: vuelos y embarque",
        "subtitle": "Vuelos, pases y reservas",
        "privacyPolicyUrl": PRIVACY_URL,
    },
    "hr": {
        "name": "SkyObs: letovi i karte",
        "subtitle": "Praćenje letova i putovanja",
        "privacyPolicyUrl": PRIVACY_URL,
    },
}

# App Store Version Localizations (keywords <= 100, promotionalText <= 170, description <= 4000)
VERSION_LOCALIZATIONS: dict[str, dict[str, str]] = {
    "en-US": {
        "promotionalText": "Track flights, offline boarding passes, and multimodal trip bookings with multi-currency budgets and cancellation deadlines — no accounts, no ads, no subscriptions.",
        "keywords": "flight tracker,boarding pass,trip wallet,airline,airport,gate,delay,travel,radar,offline,itinerary",
        "supportUrl": SITE_URL,
        "marketingUrl": SITE_URL,
        "description": (
            "SkyObs puts your entire trip on one calm, offline-ready screen: flight status, gates, delays, "
            "airport weather, aircraft info, boarding passes, and multimodal bookings.\n\n"
            "You always see where each field comes from. SkyObs has no accounts, no ads, and no built-in API keys — "
            "when you connect a flight data provider, requests go directly from your iPhone using your own key.\n\n"
            "WORKS OUT OF THE BOX (NO KEY NEEDED)\n"
            "• Add flights manually or import boarding passes (QR / Aztec / PDF417 / BCBP) and PDFs locally\n"
            "• Offline Wallet for boarding passes, hotel/train/transfer bookings, notes, and attachments\n"
            "• Trip budget summary by currency, refundable deposit peak tracking, and free-cancellation deadlines\n"
            "• Airport weather, local time zones, connection checks, flight logbook, and statistics\n"
            "• Local offline reminders for departures and free-cancellation deadlines\n"
            "• Built-in demo flight to explore every feature immediately\n"
            "• 10 in-app languages: English, Russian, German, Spanish, Croatian, Bosnian, Serbian (Latin & Cyrillic), and Montenegrin (Latin & Cyrillic)\n\n"
            "WITH YOUR OWN API KEYS (OPTIONAL BYOK)\n"
            "• OAG, AeroDataBox, SkyLink, Yandex Schedules, OpenSky, ADSB.lol, adsb.fi, VariFlight\n"
            "• Local request budget counters and economy polling windows keep your quotas under control\n\n"
            "YOUR DATA STAYS ON YOUR IPHONE\n"
            "No registration, no tracking, no ads. Encrypted backups (.skyobs, .skyobs-wallet, .skyobs-keys) "
            "are created locally with your own password.\n\n"
            "Disclaimer: Data sources are unofficial and not for navigation. Always confirm departure times and gates with your airline. "
            "SkyObs is not affiliated with data providers, airlines, airports, or government agencies."
        ),
    },
    "ru": {
        "promotionalText": "Рейсы, офлайн-посадочные талоны и мультимодальные брони с бюджетом по валютам и дедлайнами отмены — без регистрации, рекламы и подписок.",
        "keywords": "трекер рейсов,посадочный талон,авиабилеты,табло,аэропорт,выход,задержка,путешествия,радар,офлайн",
        "supportUrl": SITE_URL,
        "marketingUrl": SITE_URL,
        "description": (
            "SkyObs собирает всю поездку на одном экране: статус рейса, выход на посадку, задержки, погоду "
            "в аэропортах, сведения о борте, посадочные талоны и бронирования отелей и наземного транспорта.\n\n"
            "Рядом с данными всегда видно источник. В SkyObs нет регистрации, рекламы и встроенных ключей — "
            "при подключении поставщиков запросы с вашим ключом уходят с iPhone напрямую провайдеру.\n\n"
            "РАБОТАЕТ СРАЗУ БЕЗ КЛЮЧЕЙ\n"
            "• Добавление рейсов вручную, локальный разбор посадочных талонов (QR / Aztec / PDF417 / BCBP) и PDF\n"
            "• Офлайн-кошелёк: посадочные талоны, брони отелей, поездов и трансферов, заметки и скриншоты\n"
            "• Сводка «Бюджет, депозиты и отмены»: итоги по валютам, пик возвратных депозитов и сроки бесплатной отмены\n"
            "• Погода в аэропортах, местное время, проверка пересадок, журнал полётов и статистика\n"
            "• Локальные офлайн-напоминания о вылетах и дедлайнах отмены\n"
            "• Демо-рейс, чтобы сразу посмотреть все возможности\n"
            "• 10 языков интерфейса: английский, русский, немецкий, испанский, хорватский, боснийский, сербский и черногорский (латиница и кириллица)\n\n"
            "С ВАШИМИ КЛЮЧАМИ (ПО ЖЕЛАНИЮ)\n"
            "• OAG, AeroDataBox, SkyLink, Яндекс Расписания, OpenSky, ADSB.lol, adsb.fi, VariFlight\n"
            "• Локальные счётчики квот и экономные окна опроса берегут лимиты ваших тарифов\n\n"
            "ДАННЫЕ ОСТАЮТСЯ НА ВАШЕМ IPHONE\n"
            "Никаких аккаунтов, рекламы и подписок. Резервные копии (.skyobs, .skyobs-wallet, .skyobs-keys) шифруются паролем локально.\n\n"
            "Источники неофициальные и не подходят для навигации. Время вылета и выход всегда сверяйте с табло и авиакомпанией."
        ),
    },
    "de-DE": {
        "promotionalText": "Flugstatus, Offline-Bordkarten und Reisebuchungen mit Währungsbudget, Kautionen und Stornofristen — ohne Konto, Werbung oder Abo.",
        "keywords": "flugtracker,bordkarte,reise,flughafen,flugstatus,gate,verspätung,flugplan,radar,offline,wallet",
        "supportUrl": SITE_URL,
        "marketingUrl": SITE_URL,
        "description": (
            "SkyObs bündelt deine gesamte Reise auf einen Blick: Flugstatus, Gate, Verspätungen, Flughafenwetter, "
            "Flugzeugdaten, Bordkarten sowie Hotel- und Transferbuchungen.\n\n"
            "Keine Registrierung, keine Werbung, keine integrierten API-Schlüssel: Wenn du eigene Datenquellen verbindest, "
            "sendet dein iPhone Anfragen direkt an den jeweiligen Anbieter.\n\n"
            "SOFORT NUTZBAR (OHNE SCHLÜSSEL)\n"
            "• Flüge manuell hinzufügen oder Bordkarten (QR / Aztec / PDF417 / BCBP) und PDFs lokal einlesen\n"
            "• Offline-Wallet für Bordkarten, Hotels, Züge, Transfers, Notizen und Belege\n"
            "• Reisebudget nach Währungen, Kautions-Spitzen und kostenlose Stornofristen im Blick\n"
            "• Flughafenwetter, Ortszeiten, Umsteigeprüfung, Flugbuch und persönliche Statistik\n"
            "• Lokale Offline-Erinnerungen vor Abflug und Stornofristen\n"
            "• Demo-Flug zum sofortigen Ausprobieren\n"
            "• 10 App-Sprachen inklusive Deutsch, Englisch, Russisch, Spanisch und Balkankreissprachen\n\n"
            "MIT EIGENEN API-SCHLÜSSELN (OPTIONAL)\n"
            "• OAG, AeroDataBox, SkyLink, Yandex Schedules, OpenSky, ADSB.lol, adsb.fi, VariFlight\n"
            "• Lokale Kontingentzähler schützen deine monatlichen Limits\n\n"
            "DATEN BLEIBEN AUF DEINEM IPHONE\n"
            "Alle Reisen, Bordkarten und Schlüssel bleiben lokal; verschlüsselte Backups werden direkt auf dem Gerät erstellt.\n\n"
            "Hinweis: Datenquellen sind inoffiziell und nicht zur Navigation geeignet. Prüfe Abflugzeiten und Gates immer bei der Airline."
        ),
    },
    "es-ES": {
        "promotionalText": "Vuelos, tarjetas de embarque sin conexión y reservas con presupuesto por divisas y plazos de cancelación — sin cuentas, anuncios ni suscripciones.",
        "keywords": "vuelos,tarjeta de embarque,aeropuerto,puerta,retraso,viajes,radar,itinerario,sin conexión,wallet",
        "supportUrl": SITE_URL,
        "marketingUrl": SITE_URL,
        "description": (
            "SkyObs reúne todo tu viaje en una sola pantalla sin conexión: estado del vuelo, puerta, retrasos, "
            "clima del aeropuerto, datos del avión, tarjetas de embarque y reservas de hoteles o traslados.\n\n"
            "Sin cuentas, sin anuncios y sin claves integradas: si conectas proveedores de vuelos, las solicitudes salen "
            "directamente desde tu iPhone con tu propia clave.\n\n"
            "LISTO SIN CLAVES\n"
            "• Añade vuelos manualmente o importa tarjetas de embarque (QR / Aztec / PDF417 / BCBP) y PDF en local\n"
            "• Cartera sin conexión para tarjetas de embarque, hoteles, trenes, traslados, notas y capturas\n"
            "• Resumen de presupuesto por divisa, depósitos reembolsables y fechas límite de cancelación gratuita\n"
            "• Clima aeroportuario, horarios locales, control de escalas, registro de vuelos y estadísticas\n"
            "• Recordatorios locales sin conexión para salidas y cancelaciones\n"
            "• Vuelo de demostración integrado y 10 idiomas dentro de la app\n\n"
            "CON TUS PROPIAS CLAVES API (OPCIONAL)\n"
            "• OAG, AeroDataBox, SkyLink, Yandex Schedules, OpenSky, ADSB.lol, adsb.fi y VariFlight\n"
            "• Contadores locales de cuota para controlar tus límites\n\n"
            "TUS DATOS SE QUEDAN EN TU IPHONE\n"
            "Copias de seguridad cifradas localmente con tu contraseña (.skyobs, .skyobs-wallet, .skyobs-keys).\n\n"
            "Aviso: Las fuentes son no oficiales y no aptas para navegación. Confirma siempre horarios y puertas con tu aerolínea."
        ),
    },
    "hr": {
        "promotionalText": "Praćenje letova, ukrcajne propusnice izvan mreže i rezervacije putovanja s budžetom po valutama i rokovima otkazivanja — bez računa i oglasa.",
        "keywords": "praćenje letova,ukrcajna propusnica,zračna luka,let,kašnjenje,putovanja,radar,izvan mreže,novčanik",
        "supportUrl": SITE_URL,
        "marketingUrl": SITE_URL,
        "description": (
            "SkyObs okuplja cijelo putovanje na jednom zaslonu spremnom za rad izvan mreže: status leta, izlaz, "
            "kašnjenja, vrijeme u zračnoj luci, podatke o zrakoplovu, ukrcajne propusnice i rezervacije smještaja i prijevoza.\n\n"
            "Bez registracije, bez oglasa i bez ugrađenih API ključeva — kada povežete izvore podataka, zahtjevi idu "
            "izravno s vašeg iPhonea pomoću vašeg ključa.\n\n"
            "RADI ODMAH BEZ KLJUČA\n"
            "• Ručni unos letova ili lokalno učitavanje ukrcajnih propusnica (QR / Aztec / PDF417 / BCBP) i PDF dokumenata\n"
            "• Izvanmrežni novčanik za propusnice, hotele, vlakove, transfere, bilješke i snimke zaslona\n"
            "• Sažetak budžeta po valutama, povratni depoziti i rokovi besplatnog otkazivanja\n"
            "• Vrijeme u zračnim lukama, lokalno vrijeme, provjera presjedanja, dnevnik letova i statistika\n"
            "• Lokalne obavijesti izvan mreže za polaske i rokove otkazivanja\n"
            "• Demo let za brzo isprobavanje i 10 jezika u aplikaciji (hrvatski, bosanski, srpski, crnogorski, engleski, ruski, njemački, španjolski)\n\n"
            "S VAŠIM API KLJUČEVIMA (PO IZBORU)\n"
            "• OAG, AeroDataBox, SkyLink, Yandex Schedules, OpenSky, ADSB.lol, adsb.fi, VariFlight\n\n"
            "PODACI OSTAJU NA VAŠEM IPHONEU\n"
            "Šifrirane sigurnosne kopije izrađuju se lokalno na uređaju.\n\n"
            "Napomena: Izvori podataka su neslužbeni i nisu za navigaciju. Vrijeme polaska i izlaz uvijek provjerite kod zrakoplovne tvrtke."
        ),
    },
}

# TestFlight Beta App Localizations
BETA_APP_LOCALIZATIONS: dict[str, dict[str, str]] = {
    "en-US": {
        "feedbackEmail": FEEDBACK_EMAIL,
        "marketingUrl": SITE_URL,
        "privacyPolicyUrl": PRIVACY_URL,
        "description": (
            "SkyObs iOS Beta — offline-ready flight tracker, boarding pass wallet, multimodal trip bookings "
            "(budgets, deposits, free-cancellation deadlines), and live client tracking links. "
            "No sign-in required; open Flights and try the built-in Demo Flight or add your own trip."
        ),
    },
    "ru": {
        "feedbackEmail": FEEDBACK_EMAIL,
        "marketingUrl": SITE_URL,
        "privacyPolicyUrl": PRIVACY_URL,
        "description": (
            "Бета-версия SkyObs для iPhone — отслеживание рейсов, офлайн-кошелёк посадочных талонов и броней "
            "(бюджеты, депозиты, дедлайны бесплатной отмены) и клиентские ссылки. "
            "Вход не нужен: откройте «Рейсы» и посмотрите демо-рейс или добавьте свой."
        ),
    },
    "de-DE": {
        "feedbackEmail": FEEDBACK_EMAIL,
        "marketingUrl": SITE_URL,
        "privacyPolicyUrl": PRIVACY_URL,
        "description": (
            "SkyObs iOS Beta — Offline-Flugtracker, Bordkarten-Wallet, Reisebuchungen (Budget, Kautionen, Stornofristen). "
            "Kein Konto erforderlich: einfach den Demo-Flug starten oder eigene Flüge hinzufügen."
        ),
    },
    "es-ES": {
        "feedbackEmail": FEEDBACK_EMAIL,
        "marketingUrl": SITE_URL,
        "privacyPolicyUrl": PRIVACY_URL,
        "description": (
            "SkyObs iOS Beta — seguimiento de vuelos sin conexión, cartera de tarjetas de embarque y reservas de viaje. "
            "Sin registro: prueba el vuelo de demostración o añade tu propio viaje."
        ),
    },
    "hr": {
        "feedbackEmail": FEEDBACK_EMAIL,
        "marketingUrl": SITE_URL,
        "privacyPolicyUrl": PRIVACY_URL,
        "description": (
            "SkyObs iOS Beta — praćenje letova, izvanmrežni novčanik ukrcajnih propusnica i rezervacija putovanja. "
            "Prijava nije potrebna: isprobajte demo let ili dodajte vlastito putovanje."
        ),
    },
}

# TestFlight "What to Test" per locale
BETA_WHATS_NEW: dict[str, str] = {
    "en-US": (
        "First iOS TestFlight beta of SkyObs 1.0:\n"
        "• Tap 'Show demo flight' on Flights or add any flight manually / from boarding pass\n"
        "• Test the offline Wallet & Trip Bookings (multi-currency budgets, deposits, cancellation deadlines, screenshot attachments)\n"
        "• Test local iOS notifications, native Share sheet, haptic feedback, and switching between all 10 languages in Settings\n"
        "• Optional: connect your own BYOK API keys (OAG, AeroDataBox, SkyLink, VariFlight MCP, ADSB.lol) directly via native URLSession"
    ),
    "ru": (
        "Первая iOS бета SkyObs 1.0 в TestFlight:\n"
        "• На вкладке «Рейсы» нажмите «Показать демо-рейс» или добавьте свой рейс / посадочный талон\n"
        "• Проверьте офлайн-кошелёк и брони поездки (бюджет по валютам, депозиты, дедлайны отмены, скриншоты)\n"
        "• Проверьте локальные iOS-уведомления, системное «Поделиться» и переключение всех 10 языков в настройках\n"
        "• По желанию подключите свои API-ключи (OAG, AeroDataBox, SkyLink, VariFlight MCP, ADSB.lol)"
    ),
    "de-DE": (
        "Erste iOS-TestFlight-Beta von SkyObs 1.0:\n"
        "• Demo-Flug auf der Startseite testen oder eigene Flüge / Bordkarten hinzufügen\n"
        "• Offline-Wallet, Reisebudget, Kautionen, Stornofristen und Screenshots prüfen\n"
        "• Lokale iOS-Benachrichtigungen, Teilen-Menü und alle 10 Sprachen in den Einstellungen testen"
    ),
    "es-ES": (
        "Primera beta de SkyObs 1.0 en TestFlight:\n"
        "• Prueba el vuelo de demostración o añade tus vuelos y tarjetas de embarque\n"
        "• Revisa la cartera sin conexión, presupuestos por divisa, depósitos y fechas de cancelación\n"
        "• Prueba las notificaciones locales de iOS, compartir nativo y los 10 idiomas en Ajustes"
    ),
    "hr": (
        "Prva iOS TestFlight beta verzija SkyObs 1.0:\n"
        "• Isprobajte demo let ili dodajte vlastite letove i ukrcajne propusnice\n"
        "• Provjerite izvanmrežni novčanik, budžet po valutama, depozite i rokove otkazivanja\n"
        "• Testirajte lokalne iOS obavijesti, dijeljenje i svih 10 jezika u Postavkama"
    ),
}

BETA_REVIEW_NOTES = (
    "No account, login, or subscription is required. "
    "On the Flights tab, tap 'Show demo flight' to preview a complete trip immediately, or add any flight manually. "
    "Explore the offline Wallet tab (boarding passes, multimodal trip bookings, multi-currency budgets, deposits, cancellation deadlines) "
    "and Settings (10 in-app languages, local encrypted backups, optional BYOK flight data providers). "
    "All third-party API keys are completely optional and entered by the user."
)


def validate_metadata() -> None:
    """Offline self-check for Apple App Store Connect field constraints."""
    assert PRIMARY_LOCALE in STORE_LOCALES
    for locale in STORE_LOCALES:
        info = APP_INFO_LOCALIZATIONS[locale]
        assert 1 <= len(info["name"]) <= 30, f"{locale} name too long: {len(info['name'])}"
        assert 1 <= len(info["subtitle"]) <= 30, f"{locale} subtitle too long: {len(info['subtitle'])}"
        assert info["privacyPolicyUrl"].startswith("https://")

        ver = VERSION_LOCALIZATIONS[locale]
        assert 1 <= len(ver["promotionalText"]) <= 170, f"{locale} promotionalText too long: {len(ver['promotionalText'])}"
        assert 1 <= len(ver["keywords"]) <= 100, f"{locale} keywords too long: {len(ver['keywords'])}"
        assert 1 <= len(ver["description"]) <= 4000, f"{locale} description too long: {len(ver['description'])}"
        assert ver["supportUrl"].startswith("https://")
        assert ver["marketingUrl"].startswith("https://")

        beta = BETA_APP_LOCALIZATIONS[locale]
        assert beta["feedbackEmail"] and "@" in beta["feedbackEmail"]
        assert beta["privacyPolicyUrl"].startswith("https://")
        assert 1 <= len(beta["description"]) <= 4000

        wn = BETA_WHATS_NEW[locale]
        assert 1 <= len(wn) <= 4000


class AscClient:
    BASE = "https://api.appstoreconnect.apple.com"

    def __init__(self, key_id: str, issuer_id: str, key_path: Path) -> None:
        import jwt  # PyJWT[crypto]

        private_key = key_path.read_text(encoding="utf8")
        now = int(time.time())
        payload = {
            "iss": issuer_id,
            "iat": now - 30,
            "exp": now + 15 * 60,
            "aud": "appstoreconnect-v1",
        }
        token = jwt.encode(payload, private_key, algorithm="ES256", headers={"kid": key_id, "typ": "JWT"})
        self.token = token.decode("utf8") if isinstance(token, bytes) else token

    def request(self, method: str, path: str, body: dict[str, Any] | None = None) -> dict[str, Any]:
        url = path if path.startswith("https://") else f"{self.BASE}{path}"
        data = json.dumps(body).encode("utf8") if body is not None else None
        headers = {
            "Authorization": f"Bearer {self.token}",
            "Accept": "application/json",
        }
        if data is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                raw = resp.read().decode("utf8").strip()
                return json.loads(raw) if raw else {}
        except urllib.error.HTTPError as exc:
            err_body = exc.read().decode("utf8", errors="replace")
            try:
                parsed = json.loads(err_body)
                details = "; ".join(
                    f"{e.get('code', '')}: {e.get('title', '')} ({e.get('detail', '')})"
                    for e in parsed.get("errors", [])
                )
            except Exception:
                details = err_body[:400]
            raise RuntimeError(f"ASC API {method} {path} -> HTTP {exc.code}: {details}") from exc


def sync_all(
    client: AscClient,
    configure_beta_group: bool,
    beta_group_name: str,
    public_link_limit: int,
    submit_beta_review: bool,
    contact_first_name: str,
    contact_last_name: str,
    contact_phone: str,
) -> list[str]:
    summary: list[str] = []

    apps = client.request("GET", f"/v1/apps?filter[bundleId]={urllib.parse.quote(BUNDLE_ID)}").get("data", [])
    if not apps:
        raise RuntimeError(f"App not found in App Store Connect for bundleId={BUNDLE_ID}")
    app = apps[0]
    app_id = app["id"]
    primary_locale = app.get("attributes", {}).get("primaryLocale")
    summary.append(f"- **App:** `{BUNDLE_ID}` (ID `{app_id}`, primaryLocale=`{primary_locale}`)")

    # 1. App Info + Primary Category + 5 Localizations
    app_infos = client.request("GET", f"/v1/apps/{app_id}/appInfos?limit=5").get("data", [])
    editable_info = next(
        (i for i in app_infos if i.get("attributes", {}).get("appStoreState") not in ("READY_FOR_SALE", "REMOVED_FROM_SALE")),
        app_infos[0] if app_infos else None,
    )
    if editable_info:
        info_id = editable_info["id"]
        try:
            client.request(
                "PATCH",
                f"/v1/appInfos/{info_id}",
                {
                    "data": {
                        "type": "appInfos",
                        "id": info_id,
                        "relationships": {
                            "primaryCategory": {"data": {"type": "appCategories", "id": "TRAVEL"}},
                        },
                    }
                },
            )
            summary.append("- **Primary Category:** `TRAVEL`")
        except Exception as exc:
            summary.append(f"- **Primary Category:** skipped ({exc})")

        existing_info_locs = {
            item["attributes"]["locale"]: item
            for item in client.request("GET", f"/v1/appInfos/{info_id}/appInfoLocalizations?limit=50").get("data", [])
        }
        updated_info: list[str] = []
        for locale in STORE_LOCALES:
            desired = dict(APP_INFO_LOCALIZATIONS[locale])
            if locale in existing_info_locs:
                loc_id = existing_info_locs[locale]["id"]
                cur_name = existing_info_locs[locale].get("attributes", {}).get("name")
                # Keep existing primary name if already registered, update subtitle & privacy URL cleanly
                patch_attrs = {
                    "subtitle": desired["subtitle"],
                    "privacyPolicyUrl": desired["privacyPolicyUrl"],
                }
                if cur_name and cur_name != desired["name"] and locale != PRIMARY_LOCALE:
                    patch_attrs["name"] = desired["name"]
                try:
                    client.request(
                        "PATCH",
                        f"/v1/appInfoLocalizations/{loc_id}",
                        {"data": {"type": "appInfoLocalizations", "id": loc_id, "attributes": patch_attrs}},
                    )
                    updated_info.append(locale)
                except Exception as exc:
                    summary.append(f"- **appInfoLocalization `{locale}`:** warning ({exc})")
            else:
                try:
                    client.request(
                        "POST",
                        "/v1/appInfoLocalizations",
                        {
                            "data": {
                                "type": "appInfoLocalizations",
                                "attributes": {"locale": locale, **desired},
                                "relationships": {"appInfo": {"data": {"type": "appInfos", "id": info_id}}},
                            }
                        },
                    )
                    updated_info.append(locale)
                except Exception:
                    # Fallback if localized name conflicts globally on App Store: retry with "SkyObs"
                    fallback = {**desired, "name": "SkyObs"}
                    client.request(
                        "POST",
                        "/v1/appInfoLocalizations",
                        {
                            "data": {
                                "type": "appInfoLocalizations",
                                "attributes": {"locale": locale, **fallback},
                                "relationships": {"appInfo": {"data": {"type": "appInfos", "id": info_id}}},
                            }
                        },
                    )
                    updated_info.append(f"{locale}(SkyObs)")
        summary.append(f"- **App Info Localizations (subtitle + privacy URL):** `{', '.join(updated_info)}`")

    # 2. App Store Version Localizations (description, keywords, promotionalText, support/marketing URLs)
    versions = client.request("GET", f"/v1/apps/{app_id}/appStoreVersions?filter[platform]=IOS&limit=5").get("data", [])
    editable_ver = next(
        (v for v in versions if v.get("attributes", {}).get("appStoreState") in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED")),
        versions[0] if versions else None,
    )
    if editable_ver:
        ver_id = editable_ver["id"]
        ver_str = editable_ver.get("attributes", {}).get("versionString")
        existing_ver_locs = {
            item["attributes"]["locale"]: item
            for item in client.request("GET", f"/v1/appStoreVersions/{ver_id}/appStoreVersionLocalizations?limit=50").get("data", [])
        }
        updated_ver: list[str] = []
        for locale in STORE_LOCALES:
            attrs = dict(VERSION_LOCALIZATIONS[locale])
            if locale in existing_ver_locs:
                loc_id = existing_ver_locs[locale]["id"]
                client.request(
                    "PATCH",
                    f"/v1/appStoreVersionLocalizations/{loc_id}",
                    {"data": {"type": "appStoreVersionLocalizations", "id": loc_id, "attributes": attrs}},
                )
            else:
                client.request(
                    "POST",
                    "/v1/appStoreVersionLocalizations",
                    {
                        "data": {
                            "type": "appStoreVersionLocalizations",
                            "attributes": {"locale": locale, **attrs},
                            "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": ver_id}}},
                        }
                    },
                )
            updated_ver.append(locale)
        try:
            client.request(
                "PATCH",
                f"/v1/appStoreVersions/{ver_id}",
                {"data": {"type": "appStoreVersions", "id": ver_id, "attributes": {"copyright": "2027 SkyObs"}}},
            )
        except Exception:
            pass
        if primary_locale != PRIMARY_LOCALE:
            try:
                client.request(
                    "PATCH",
                    f"/v1/apps/{app_id}",
                    {"data": {"type": "apps", "id": app_id, "attributes": {"primaryLocale": PRIMARY_LOCALE}}},
                )
                primary_locale = PRIMARY_LOCALE
                summary.append(f"- **Primary Locale Updated:** `{PRIMARY_LOCALE}`")
            except Exception as exc:
                summary.append(f"- **Primary Locale Update (`{PRIMARY_LOCALE}`):** warning ({exc})")
        summary.append(f"- **App Store Version `{ver_str}` Localizations:** `{', '.join(updated_ver)}`")

    # 3. TestFlight Beta App Localizations (all 5 locales)
    existing_beta_locs = {
        item["attributes"]["locale"]: item
        for item in client.request("GET", f"/v1/apps/{app_id}/betaAppLocalizations?limit=50").get("data", [])
    }
    updated_beta: list[str] = []
    for locale in STORE_LOCALES:
        attrs = dict(BETA_APP_LOCALIZATIONS[locale])
        if locale in existing_beta_locs:
            loc_id = existing_beta_locs[locale]["id"]
            client.request(
                "PATCH",
                f"/v1/betaAppLocalizations/{loc_id}",
                {"data": {"type": "betaAppLocalizations", "id": loc_id, "attributes": attrs}},
            )
        else:
            client.request(
                "POST",
                "/v1/betaAppLocalizations",
                {
                    "data": {
                        "type": "betaAppLocalizations",
                        "attributes": {"locale": locale, **attrs},
                        "relationships": {"app": {"data": {"type": "apps", "id": app_id}}},
                    }
                },
            )
        updated_beta.append(locale)
    summary.append(f"- **TestFlight Beta App Localizations:** `{', '.join(updated_beta)}`")

    # 4. TestFlight Beta App Review Detail
    review_attrs: dict[str, Any] = {
        "contactEmail": FEEDBACK_EMAIL,
        "demoAccountRequired": False,
        "notes": BETA_REVIEW_NOTES,
    }
    if contact_first_name:
        review_attrs["contactFirstName"] = contact_first_name
    if contact_last_name:
        review_attrs["contactLastName"] = contact_last_name
    if contact_phone:
        review_attrs["contactPhone"] = contact_phone
    try:
        review_detail = client.request("GET", f"/v1/apps/{app_id}/betaAppReviewDetail").get("data")
        if review_detail:
            rd_id = review_detail["id"]
            client.request(
                "PATCH",
                f"/v1/betaAppReviewDetails/{rd_id}",
                {"data": {"type": "betaAppReviewDetails", "id": rd_id, "attributes": review_attrs}},
            )
            summary.append("- **TestFlight Beta Review Details:** updated (`demoAccountRequired=false`, review notes set)")
    except Exception as exc:
        summary.append(f"- **TestFlight Beta Review Details:** warning ({exc})")

    # 5. Latest Build -> What to Test (all 5 locales) + External Public Beta Group
    builds = client.request("GET", f"/v1/builds?filter[app]={app_id}&sort=-version&limit=5").get("data", [])
    latest_build = builds[0] if builds else None
    if latest_build:
        build_id = latest_build["id"]
        build_num = latest_build.get("attributes", {}).get("version")
        build_state = latest_build.get("attributes", {}).get("processingState")
        summary.append(f"- **Latest Build Found:** build `{build_num}` (state=`{build_state}`)")

        existing_wn = {
            item["attributes"]["locale"]: item
            for item in client.request("GET", f"/v1/builds/{build_id}/betaBuildLocalizations?limit=50").get("data", [])
        }
        updated_wn: list[str] = []
        for locale in STORE_LOCALES:
            wn = BETA_WHATS_NEW[locale]
            if locale in existing_wn:
                wn_id = existing_wn[locale]["id"]
                client.request(
                    "PATCH",
                    f"/v1/betaBuildLocalizations/{wn_id}",
                    {"data": {"type": "betaBuildLocalizations", "id": wn_id, "attributes": {"whatsNew": wn}}},
                )
            else:
                client.request(
                    "POST",
                    "/v1/betaBuildLocalizations",
                    {
                        "data": {
                            "type": "betaBuildLocalizations",
                            "attributes": {"locale": locale, "whatsNew": wn},
                            "relationships": {"build": {"data": {"type": "builds", "id": build_id}}},
                        }
                    },
                )
            updated_wn.append(locale)
        summary.append(f"- **TestFlight 'What to Test' (build `{build_num}`):** `{', '.join(updated_wn)}`")

        if configure_beta_group:
            groups = client.request("GET", f"/v1/apps/{app_id}/betaGroups?limit=50").get("data", [])
            ext_group = next(
                (g for g in groups if not g.get("attributes", {}).get("isInternalGroup") and g.get("attributes", {}).get("name") == beta_group_name),
                None,
            )
            if not ext_group:
                created = client.request(
                    "POST",
                    "/v1/betaGroups",
                    {
                        "data": {
                            "type": "betaGroups",
                            "attributes": {
                                "name": beta_group_name,
                                "isInternalGroup": False,
                                "feedbackEnabled": True,
                            },
                            "relationships": {"app": {"data": {"type": "apps", "id": app_id}}},
                        }
                    },
                )
                ext_group = created.get("data")
            if ext_group:
                group_id = ext_group["id"]
                pub_link = ext_group.get("attributes", {}).get("publicLink")
                if build_state == "VALID":
                    try:
                        client.request(
                            "POST",
                            f"/v1/betaGroups/{group_id}/relationships/builds",
                            {"data": [{"type": "builds", "id": build_id}]},
                        )
                    except Exception as exc:
                        summary.append(f"- **Attach build to beta group:** info ({exc})")
                    # Enable public link after build is attached if not yet active
                    if not pub_link:
                        try:
                            patched = client.request(
                                "PATCH",
                                f"/v1/betaGroups/{group_id}",
                                {
                                    "data": {
                                        "type": "betaGroups",
                                        "id": group_id,
                                        "attributes": {
                                            "publicLinkEnabled": True,
                                            "publicLinkLimitEnabled": public_link_limit > 0,
                                            **({"publicLinkLimit": public_link_limit} if public_link_limit > 0 else {}),
                                            "feedbackEnabled": True,
                                        },
                                    }
                                },
                            )
                            pub_link = patched.get("data", {}).get("attributes", {}).get("publicLink")
                        except Exception as exc:
                            summary.append(f"- **Public link activation:** pending Beta Review ({exc})")
                    if submit_beta_review:
                        try:
                            client.request(
                                "POST",
                                "/v1/betaAppReviewSubmissions",
                                {"data": {"type": "betaAppReviewSubmissions", "relationships": {"build": {"data": {"type": "builds", "id": build_id}}}}},
                            )
                            summary.append(f"- **Beta App Review:** submitted build `{build_num}`!")
                        except Exception as exc:
                            summary.append(f"- **Beta App Review:** note ({exc})")
                summary.append(
                    f"- **External Beta Group:** `{beta_group_name}` (limit={public_link_limit}, publicLink={pub_link or 'activates after Beta App Review'})"
                )
    else:
        summary.append("- **Builds:** none found yet (re-run after TestFlight finishes processing build)")

    return summary


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--validate-only", action="store_true", help="Validate all localizations offline without network calls")
    parser.add_argument("--key-id", default=os.environ.get("ASC_KEY_ID", ""))
    parser.add_argument("--issuer-id", default=os.environ.get("ASC_ISSUER_ID", ""))
    parser.add_argument("--key-path", default=os.environ.get("ASC_KEY_PATH", ""))
    parser.add_argument("--configure-beta-group", choices=("true", "false"), default="true")
    parser.add_argument("--beta-group-name", default="SkyObs Public Beta")
    parser.add_argument("--public-link-limit", type=int, default=100)
    parser.add_argument("--submit-beta-review", choices=("true", "false"), default="false")
    parser.add_argument("--contact-first-name", default="")
    parser.add_argument("--contact-last-name", default="")
    parser.add_argument("--contact-phone", default="")
    args = parser.parse_args()

    validate_metadata()
    if args.validate_only:
        print(f"ASC metadata validation OK: {len(STORE_LOCALES)} locales ({', '.join(STORE_LOCALES)})")
        return

    if not args.key_id.strip() or not args.issuer_id.strip() or not args.key_path.strip():
        raise SystemExit("Missing ASC_KEY_ID, ASC_ISSUER_ID, or ASC_KEY_PATH")

    client = AscClient(args.key_id.strip(), args.issuer_id.strip(), Path(args.key_path.strip()))
    lines = sync_all(
        client,
        configure_beta_group=(args.configure_beta_group == "true"),
        beta_group_name=args.beta_group_name.strip() or "SkyObs Public Beta",
        public_link_limit=max(0, args.public_link_limit),
        submit_beta_review=(args.submit_beta_review == "true"),
        contact_first_name=args.contact_first_name.strip(),
        contact_last_name=args.contact_last_name.strip(),
        contact_phone=args.contact_phone.strip(),
    )
    report = "### App Store Connect & TestFlight Metadata Sync\n" + "\n".join(lines) + "\n"
    print(report)
    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_file:
        with open(summary_file, "a", encoding="utf8") as f:
            f.write(report)


if __name__ == "__main__":
    main()
