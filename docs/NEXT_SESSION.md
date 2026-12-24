# SkyObs · статус и план следующей сессии

**Актуальное состояние (23.12.2026, `origin/main` = `77c14c9`):**
- **Android (`4.0.11 (411)`):** `133` `.kt` файлов (`33 758` LOC), `60` тест-файлов, паритет строк **`RU=1303 EN=1303`**.
  - Последний опубликованный релиз GitHub (`Latest`, под Obtainium): https://github.com/henri13que/SkyobsFlight/releases/tag/v4.0.11
  - Свежая сборка APK (установлена на Motorola `192.168.1.60:36453`): `SkyObs-v4.0.11-arm64-debug.apk` (`130 321 213` Б, SHA-256 `8B9AED6A3E6F59247137E743CBD69CCCC5939FB3CC18B0C7BB701AD12185A15C`).
- **Web (`TEST 1.0.2`):** `34` `.mjs` модуля (`10 445` LOC), `19` тест-файлов (**`127/127 pass`**), `verify-packages.py` → **`40 45 OK`**.
  - **Выложено в прод (23.12.2026):** деплой Cloudflare Pages **`509bbee2-79e0-4a73-92f0-2eb057a9c4da`** (`success`), **`AGENT_HASH`** обновлён и работает (создание/открытие ссылок подтверждено).
  - **`build/skyobs-pages.zip` (свежий с `#dataHub`):** `715 195` Б, SHA-256 `88E904CB0177D411D22FAC1F9D6BB1105B945FE5FFBCBCCD6A34F09640ADEAA6` *(40 файлов)*.
  - **`build/SkyObs-Web-1.0.2-local.zip`:** `715 468` Б, SHA-256 `2532737EC13F8E8C84FD1C47EC7EB356084EA26B3DE8D59A076E2045F1A3A20E` *(45 файлов)*.
  - **Домены:** `https://skyobs.fly/` и `https://skyobs.pages.dev/` (оба `200 OK`; генерация новых ссылок и кнопок Telegram пока остаётся на `skyobs.pages.dev` — чеклист переключения зафиксирован в [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md#4-переключение-на-домен-httpsskyobsfly-отложено-до-релиза)).
- **Актуальное ревью и полная таблица паритета:** [PLATFORM_PARITY_REVIEW_2026-12-23.md](PLATFORM_PARITY_REVIEW_2026-12-23.md).
- **Предыдущие документы:** [DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md), [WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md), [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md).

---

## 1. Следующие задачи (до релиза)

- [ ] На телефоне проверить вживую:
  - `VJ775` / любой активный рейс → HTTP-код и `Попытка …` от OAG;
  - `Кошелёк` → «Багаж и бирки» (LP10, скан Code 128, фото бирки) и `.skyobs-wallet` перенос телефон ↔ ПК;
  - окно агента `Доступ к рейсу` → кнопка `Усилить данные` и счётчик `VariFlight`.
- [x] Расширить покрытие `skyguard-web/i18n.mjs` (EN) на вкладки `Рейсы`, `Аэропорты`, `Поиск`, `Итоги`.
- [ ] Перевести на EN остальной Web: окна настроек (`Модули`, `API и ключи`, `Данные и копии`, `Справочник`), остаток `Кошелька` и примечания в `visa-rules.json`.
- [ ] При желании добавить генерацию `PDF417 / Aztec` в Web и локальный `pdf.js` для чисто векторных QR в PDF.
- [ ] Вынести `BackupRepository` и `BoardingPassRepository` из `SkyGuardRepository.kt` (`3 898` LOC) и заменить `Icons.Outlined.OpenInNew` в `BaggageSection.kt:138`.
- [ ] **Плановая ревизия виз (Google Calendar `3450100@gmail.com`):**
  - **`05.01.2027 10:00 MSK`** — проверка 5-летних паспортов `NL`/`SE`.
  - **`20.06.2027 10:00 MSK`** — полугодовая ревизия 88 правил РФ и 25 хабов Шенгена.

## 2. Отложено до публичного релиза (несколько месяцев)

- [x] Задать `AGENT_HASH` в Cloudflare Pages (Production) и выгрузить свежий `build/skyobs-pages.zip` (деплой `e4cf5c2e-b016-4423-9a13-3e086a492849`, проверены `/api/v1/health`, `/api/v1/favt`, `baggage.mjs`, `boarding-rules.mjs`, `i18n.mjs`).
- [ ] Переключить генерацию новых ссылок и кнопок Telegram на `https://skyobs.fly/` по чеклисту в [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md#4-переключение-на-домен-httpsskyobsfly-отложено-до-релиза) (`ClientLinks.kt`, `agent-api.mjs`, `app.mjs`, `sources.mjs`, `api-client.mjs`, пинги и тесты) + опциональный `www.skyobs.fly`.
- [ ] 24/7 опрос (`OAG_KEY` + `skyguard-web/cron-favt/` с `HOOK_SECRET`), смена Telegram-бота (при желании).
- [ ] Добавить 4 секрета подписи в GitHub и сделать проверочный запуск (код готов, инструкция: [ANDROID_SIGNING.md](ANDROID_SIGNING.md)).
- [ ] Расширение R8 на `com.skyguard.flight.**`.
