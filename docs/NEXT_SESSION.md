# SkyObs · статус и план следующей сессии

**Актуальное состояние (23.12.2026):**
- **Git HEAD (`origin/main`):** **`9cbb60a`** (Android **`4.0.11 (411)`**).
- **Android (`Latest` на GitHub Releases, под Obtainium):**
  - Релиз: https://github.com/henri13que/SkyobsFlight/releases/tag/v4.0.11
  - APK: `SkyObs-v4.0.11-arm64-debug.apk` (`119 419 473` Б, SHA-256 `53BA7D9502AB5579969A84356CC7A39C1117FFC9E6540A06C7F1AB0B0C1E6E51`).
  - Установлен на `motorola_razr_70_ultra` (`192.168.1.60:36453`). Батарея/WorkManager проверены: bucket `10 (ACTIVE)`, `RUN_IN_BACKGROUND=allow`, `RUN_ANY_IN_BACKGROUND=allow`.
  - Паритет строк: **`RU=1255 EN=1255`**.
  - Последние правки: фикс ложной ошибки `"network"` при `HTTP 429` от `adsb.fi` после пустого `200 OK` от `adsb.lol` (Android + Web), честная ветка `fl_sig_quota`, показ причины/HTTP-кода и времени последней попытки OAG (`statusAttemptedAt` / `statusErrorDetail`), исключение `skyobs_docs_profile_v1.xml` и `skyobs_travel_wallet_v1.xml` из автобэкапа, `app/proguard-rules.pro`, декомпозиция `WalletDeckAndScanner.kt` / `WalletBarcodeComponents.kt` / `WeatherParsers.kt` / `AirportRegistryParsers.kt`.
- **Web (`TEST 1.0.2`):**
  - Локально: фикс `adsb.fi 429`, радиус неопределённости при `approx === true`, индикатор свежести Росавиации, проверка SHA-256 трёх копий `visa-rules.json` в `verify-packages.py`, показ времени последней попытки и HTTP-кода ошибки в карточке рейса.
  - **Домены (работают параллельно на текущей рабочей версии):** `https://skyobs.fly/` и `https://skyobs.pages.dev/`.
- **Автоматизация:** `.github/workflows/android-release.yml` (автосборка APK и выпуск `Latest` релиза при пуше тега `v*`).
- **Документация:** [DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md), [WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md), [RELEASE_AUDIT_2026-12-23.md](RELEASE_AUDIT_2026-12-23.md).

---

## 1. Отложено до публичного релиза (не трогаем несколько месяцев)

- [ ] Задать `AGENT_HASH` в Cloudflare Pages (*Variables and Secrets*), выгрузить свежий `build/skyobs-pages.zip` и проверить `/api/v1/health`.
- [ ] Настроить 24/7 опрос: `OAG_KEY` в Cloudflare Pages + `skyguard-web/cron-favt/` с `HOOK_SECRET`.
- [ ] Смена/настройка Telegram-бота, опциональный `www.skyobs.fly` и переключение дефолтных URL в 7 файлах кода на `https://skyobs.fly/`.
- [ ] Постоянный release keystore и проверка полного R8 (`packageScope` → `com.skyguard.flight.**`).

---

## 2. Текущие проверки и плановые напоминания

- [ ] На телефоне в `4.0.11` нажать *Обновить* на `VJ775` (или любом активном рейсе) и зафиксировать фактический HTTP-код/причину OAG.
- [ ] **Плановая ревизия виз (Google Calendar `3450100@gmail.com`):**
  - **`05.01.2027 10:00 MSK`** — проверка после окончания переходного периода 5-летних паспортов в `NL`/`SE`.
  - **`20.06.2027 10:00 MSK`** — полугодовая ревизия 88 правил РФ и 25 хабов Шенгена.
