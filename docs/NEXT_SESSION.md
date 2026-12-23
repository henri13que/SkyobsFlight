# SkyObs · статус и план следующей сессии

**Актуальное состояние (23.12.2026):**
- **Git HEAD (`origin/main`):** **`1ccb236`** (удалён захардкоженный резервный `AGENT_HASH` из `skyguard-web/gateway.mjs`, fail-closed).
- **Android:** **`4.0.10 (410)`** — Android 16/17 Live Updates (`ProgressStyle` + `semanticStyle` + опциональный `MetricStyle`), `SkyGuardCoverWidget`, чистые алерты (было → стало для выхода/терминала), вкладка `Ключи` (`.skyobs-keys`), даталайн UTC-сортировка, ранний триггер посадки (`-35 мин`, AGL), RU/EN локализация.
- **Web (`TEST 1.0.2`):**
  - `build/skyobs-pages.zip` (`701 042` Б, SHA-256 `5988C07DDAA0F8D710CF4CF7324610795C4AE1E662CF8E686E8A81B89CD60C6A`, `116/116 pass`).
  - `build/SkyObs-Web-1.0.2-local.zip` (`701 315` Б, SHA-256 `5E93FF57807F5A6F6FECD5B12AA0325D73BAD3111570B0BE53769029C60F67DE`).
  - **Домены (работают параллельно):** `https://skyobs.fly/` и `https://skyobs.pages.dev/` (оба `200 OK`, SSL Google Trust Services).
- **Документация и PDF:** [DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md), [WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md), а также 7 кириллических MD/PDF от 23.12.2026 (`Брошюра_SkyObs`, `Руководство_пользователя_SkyObs`, `Технический_обзор_GitHub_SkyObs`, `Сравнение_платформ_SkyObs`, `Без_установки_ссылка_и_Telegram`, `Функционал_по_вкладкам_Telegram`, `Ключи_для_тестеров`).

---

## 1. Отложено до выхода в релиз (не трогаем прод)

- [ ] Задать `AGENT_HASH` в Cloudflare Pages (*Variables and Secrets*), затем выгрузить свежий `build/skyobs-pages.zip` и проверить `/api/v1/health`.
- [ ] Настроить 24/7 опрос: `OAG_KEY` в Cloudflare Pages + `skyguard-web/cron-favt/` с `HOOK_SECRET`.
- [ ] Смена/настройка Telegram-бота, опциональный `www.skyobs.fly` и переключение дефолтных URL в 7 файлах кода на `https://skyobs.fly/`.
- [ ] Публикация GitHub Releases (`v4.0.10` как Latest для Obtainium + `web-v1.0.2` без флага Latest) и `.github/workflows/android-release.yml`.

---

## 2. Текущий технический план (выполняется локально)

- [x] `backup_rules.xml` и `data_extraction_rules.xml`: исключены `skyguard_prefs.xml`, `skyobs.personal.xml`, `skyobs.streams.xml`, `skyobs_docs_profile_v1.xml`, `skyobs_travel_wallet_v1.xml`.
- [x] `skyguard-web/verify-packages.py`: добавлена проверка SHA-256 трёх копий `visa-rules.json`.
- [ ] EN-локализация `JournalDialogs.kt` и `OpenMeteoWeather.kt` / `AirportsTab.kt` (RU/EN паритет).
- [ ] Release-аудит Android: стратегия `minSdk = 35`, шаблон безопасной release-подписи из env/local.properties, аудит R8.
- [ ] Безопасная декомпозиция `WalletTab.kt` и `SkyGuardRepository.kt`.
- [ ] Web (локально): индикатор свежести Росавиации и радиус неопределённости при `approx === true` на мини-картах.
- [ ] **Плановая ревизия виз (Google Calendar `3450100@gmail.com`):**
  - **`05.01.2027 10:00 MSK`** — проверка после окончания переходного периода 5-летних паспортов в `NL`/`SE`.
  - **`20.06.2027 10:00 MSK`** — полугодовая ревизия 88 правил РФ и 25 хабов Шенгена.

Подробный разбор: [docs/DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md) · [docs/WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md).
