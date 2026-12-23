# SkyObs · статус и план следующей сессии

**Актуальное состояние (23.12.2026):**
- **Android (`4.0.11 (411)`):** `130` `.kt` файлов (`33 156` LOC), `60` тест-файлов, паритет строк **`RU=1302 EN=1302`**.
  - Последний опубликованный релиз GitHub (`Latest`, под Obtainium): https://github.com/henri13que/SkyobsFlight/releases/tag/v4.0.11
  - Свежая локальная сборка APK: `SkyObs-v4.0.11-arm64-debug.apk` (`130 189 509` Б, SHA-256 `849C4EA37C250980B4414FBA53C00D4757966A398EBFA3559354F4CF9A2FDE36`).
- **Web (`TEST 1.0.2`):** `34` `.mjs` модуля (`10 293` LOC), `19` тест-файлов (**`127/127 pass`**), `verify-packages.py` → **`40 45 OK`**.
  - **Выложено в прод (23.12.2026):** деплой Cloudflare Pages `e4cf5c2e-b016-4423-9a13-3e086a492849` (`success`), секрет **`AGENT_HASH`** задан в Production.
  - **`build/skyobs-pages.zip`:** `711 726` Б, SHA-256 `C05D874D0C52C0D9C10813D8A29B9155C8CE86B436FE8CEFE35EA13F58B7D645` *(40 файлов)*.
  - **`build/SkyObs-Web-1.0.2-local.zip`:** `711 999` Б, SHA-256 `0FB5CB1B2E458FEE584D0DCAF58E772AED5C7D26E7830DA28ABD72F3036C7743` *(45 файлов)*.
  - **Домены:** `https://skyobs.fly/` и `https://skyobs.pages.dev/` (оба `200 OK`; генерация новых ссылок и кнопок Telegram пока остаётся на `skyobs.pages.dev` — чеклист переключения зафиксирован в [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md#4-переключение-на-домен-httpsskyobsfly-отложено-до-релиза)).
- **Актуальное ревью и полная таблица паритета:** [PLATFORM_PARITY_REVIEW_2026-12-23.md](PLATFORM_PARITY_REVIEW_2026-12-23.md).
- **Предыдущие документы:** [DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md), [WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md), [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md).

---

## 1. Следующие задачи (до релиза)

- [ ] На телефоне проверить вживую:
  - `VJ775` / любой активный рейс → HTTP-код и `Попытка …` от OAG;
  - `Кошелёк` → «Багаж и бирки» (LP10, скан Code 128, фото бирки) и `.skyobs-wallet` перенос телефон ↔ ПК;
  - окно агента `Доступ к рейсу` → кнопка `Усилить данные` и счётчик `VariFlight`.
- [ ] Расширить покрытие `skyguard-web/i18n.mjs` (EN) на вкладки `Рейсы`, `Аэропорты`, `Поиск`, `Итоги`.
- [ ] При желании добавить генерацию `PDF417 / Aztec` в Web и локальный `pdf.js` для чисто векторных QR в PDF.
- [ ] Вынести `BackupRepository` и `BoardingPassRepository` из `SkyGuardRepository.kt` (`3 898` LOC) и заменить `Icons.Outlined.OpenInNew` в `BaggageSection.kt:138`.
- [ ] **Плановая ревизия виз (Google Calendar `3450100@gmail.com`):**
  - **`05.01.2027 10:00 MSK`** — проверка 5-летних паспортов `NL`/`SE`.
  - **`20.06.2027 10:00 MSK`** — полугодовая ревизия 88 правил РФ и 25 хабов Шенгена.

## 2. Отложено до публичного релиза (несколько месяцев)

- [x] Задать `AGENT_HASH` в Cloudflare Pages (Production) и выгрузить свежий `build/skyobs-pages.zip` (деплой `e4cf5c2e-b016-4423-9a13-3e086a492849`, проверены `/api/v1/health`, `/api/v1/favt`, `baggage.mjs`, `boarding-rules.mjs`, `i18n.mjs`).
- [ ] Переключить генерацию новых ссылок и кнопок Telegram на `https://skyobs.fly/` по чеклисту в [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md#4-переключение-на-домен-httpsskyobsfly-отложено-до-релиза) (`ClientLinks.kt`, `agent-api.mjs`, `app.mjs`, `sources.mjs`, `api-client.mjs`, пинги и тесты) + опциональный `www.skyobs.fly`.
- [ ] 24/7 опрос (`OAG_KEY` + `skyguard-web/cron-favt/` с `HOOK_SECRET`), смена Telegram-бота (при желании).
- [ ] Постоянный release keystore + расширение R8 на `com.skyguard.flight.**`.
