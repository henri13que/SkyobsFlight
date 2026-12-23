# SkyObs — технический обзор (для разработчиков и тех, кто любит код)

**Репозиторий:** https://github.com/henri13que/SkyobsFlight  
**Ветка:** `main` · последний запушенный Android-релиз: **`4.0.9 (409)`** (`84d93ed`) · поверх него локально добавлены Android 17 `ProgressStyle`/`MetricStyle`, чистка уведомлений, снятие жёлтой рамки и `SkyGuardCoverWidget` · Web: **`TEST 1.0.2`**.

---

## 1. Архитектура в двух словах

Проект состоит из двух независимых, но совместимых по форматам данных клиентов:

1. **Android-приложение** (`com.skyguard.flight`, Kotlin + Jetpack Compose + Material 3 + Glance + CameraX + ML Kit + ZXing + WorkManager + osmdroid)
   - `minSdk = 35` (Android 15+), `compileSdk = 37`, `targetSdk = 37` ([app/build.gradle.kts](https://github.com/henri13que/SkyobsFlight/blob/main/app/build.gradle.kts)).
   - `91` core `.kt` + `31` UI `.kt` (`~30 000+` LOC), `57` тест-файлов, `RU=1191 / EN=1191` XML-паритет, `0` `TODO`/`FIXME`/`HACK`.
2. **Web / Telegram Mini App + Cloudflare Pages/Workers/D1** (`skyguard-web/`, vanilla ES modules, zero bundler)
   - `31` `.mjs`-модуль (`~9 500` LOC), `16` тест-файлов (`116/116 pass`), сборка `build/skyobs-pages.zip` проверяется `verify-packages.py`.
   - Автономный опрос по расписанию: `skyguard-web/cron-favt/` → `POST /api/v1/auto-poll` (OAG-only для потоков с TG-подписчиками в окне `[T−3 ч … фактический вылет]`, прилёт 1 раз, Росавиация `@favt_info` строго для вылетов РФ).

---

## 2. Карта ключевых модулей со ссылками на GitHub

### Отслеживание, опрос, телеметрия и дата/время
- [FlightModels.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/FlightModels.kt) — модели `TrackedFlight`, `FlightEndpoint`, вычисление `scheduledInstant` / `expectedInstant` / `bestInstant` и разницы времён.
- [FlightPolling.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/FlightPolling.kt) — адаптивный опрос статусов и ADS-B (`180 с → 90 с → 45 с`), окно ранней посадки `APPROACH_WINDOW_BEFORE_ETA_MS = 35 мин`, AGL-триггер `detectLandingTrigger` (`altitudeM - elevationMeters`).
- [TimeFormat.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/TimeFormat.kt) — разбор и отображение времени в часовом поясе аэропорта (никогда не подменяет часовым поясом телефона).
- [OagFlightInfo.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/OagFlightInfo.kt) — интеграция OAG Flight Info API v2.
- [PassengerTrip.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/PassengerTrip.kt) — связка сегментов поездки, расчёт `tripConnection` и эвристика MCT.

### Уведомления Android 17 и виджеты Glance
- [Notifications.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/Notifications.kt) — чистый детектор `FlightChangeDetector` (статус/время — только текущий факт; выход/терминал — `было → стало`; борт — только при известном возрасте).
- [FlightLiveNotifications.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/FlightLiveNotifications.kt) — Live Updates API 36/37: сегментированный `Notification.ProgressStyle` с точками `Point`, `setProgressTrackerIcon`, Android 17 `setSemanticStyle` (`SAFE` / `INFO` / `CAUTION` / `DANGER`), опциональный **`Notification.MetricStyle`** (`FixedTime`, `TimeDifference`, `FixedText`), статус-бар чип `setShortCriticalText`, `setRequestPromotedOngoing(true)` и кнопка `Обновить` (`LiveRefreshReceiver`).
- [SkyGuardFlightWidget.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/SkyGuardFlightWidget.kt) — 3 виджета Jetpack Glance: `SkyGuardFlightWidget` (`‹ ›`, `QR`, `↻`, `PreferencesGlanceStateDefinition`), `SkyGuardTransferWidget` и **`SkyGuardCoverWidget`** (`home_screen|keyguard`).
- [AndroidManifest.xml](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/AndroidManifest.xml) — `POST_PROMOTED_NOTIFICATIONS`, `usesCleartextTraffic="false"`, `VIEW`/`SEND` intent-фильтры `.pkpass`/PDF/изображений.

### Кошелёк (`Wallet`), BCBP, OCR и хронология
- [ui/WalletTab.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/ui/WalletTab.kt) — стопка карт в стиле Apple/Google Wallet (`zIndex`, flush overlap, тень, `HorizontalPager` с точками), зелёные кнопки и заблюренные `Fast Track` / `Lounge` коды с раскрытием по касанию и `AccessCodeValueBox` для строк 100+ символов.
- [WalletGroups.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/WalletGroups.kt) — группировка семейных билетов, автоархив `isCompletedForWallet` и **строгая UTC-сортировка** через линию перемены дат.
- [TravelWalletModels.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/TravelWalletModels.kt) и [ui/TravelWalletSection.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/ui/TravelWalletSection.kt) — 6 категорий тревел-кошелька (без банковских карт и номеров паспортов), входящих в зашифрованный `.skyobs` (`schemaVersion = 5`).
- [BarcodeCodec.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/BarcodeCodec.kt) — `PdfRenderer` + ML Kit Barcode + ZXing + **ML Kit OCR** на страницах со штрих-кодом (лимит 3 стр.).

### UI «Рейсы» и визовый модуль
- [ui/FlightsTab.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/ui/FlightsTab.kt) — карточка рейса, `dayMark` (`±1`), плашка «Линия перемены дат», плавные переходы `AnimatedContent` и `animateFloatAsState`, без жёлтой рамки.
- [ui/FlightListActions.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/ui/FlightListActions.kt) — `CompactFlight` с вылетом и прилётом + смещением дня.
- [data/visa-rules.json](https://github.com/henri13que/SkyobsFlight/blob/main/data/visa-rules.json) — 88 правил РФ + 25 хабов Шенгена (`transitHubs`), синхронизирован в `skyguard-web/` и `app/src/main/assets/`.

### Криптография, бэкапы и перенос ключей
- [ApiKeysBackup.kt](https://github.com/henri13que/SkyobsFlight/blob/main/app/src/main/java/com/skyguard/flight/ApiKeysBackup.kt) — бинарный формат `.skyobs-keys` (`"SkyKey01"` + 16B salt + 12B IV + `AES-256-GCM`, `PBKDF2WithHmacSHA256` 600k итераций) + открытый `encodePlainJson`.
- [skyguard-web/skyobs-backup.mjs](https://github.com/henri13que/SkyobsFlight/blob/main/skyguard-web/skyobs-backup.mjs) — 1-в-1 совместимая WebCrypto-реализация `.skyobs` и `.skyobs-keys`.

### Web, Telegram и шлюз Cloudflare
- [skyguard-web/wallet.mjs](https://github.com/henri13que/SkyobsFlight/blob/main/skyguard-web/wallet.mjs) — веб-кошелёк, `.pkpass`, текстовый PDF, архив, 6 категорий и единый расчёт посадки.
- [skyguard-web/gateway.mjs](https://github.com/henri13que/SkyobsFlight/blob/main/skyguard-web/gateway.mjs) — `/api/v1/*`, `auto-poll`, защита same-origin.
- [skyguard-web/bot.mjs](https://github.com/henri13que/SkyobsFlight/blob/main/skyguard-web/bot.mjs) — Telegram webhook для клиентских подписок и Росавиации.

---

## 3. Сборка, тесты и известные ограничения
- **Android tests:** `.\gradlew.bat :app:testDebugUnitTest -PskyguardArm64=true` (в частности `FlightPollingTest`, `PassengerDashboardTest`, `SkyGuardRepositoryTest`, `ReleaseRegressionTest`, `AirportAssignmentTest`).
- **Android arm64 debug APK:** `.\gradlew.bat :app:assembleDebug -PskyguardArm64=true`.
- **Web tests & package check:** `node --test` (`116/116 pass`) и `python skyguard-web/verify-packages.py`.
- **Ключевые тех. долги** (подробно в [DEEP_AUDIT_2026-12-23.md](https://github.com/henri13que/SkyobsFlight/blob/main/docs/DEEP_AUDIT_2026-12-23.md)):
  - Нет release keystore и расширенного R8 (`packageScope` пока ограничен `androidx/kotlin/kotlinx`).
  - Крупные файлы для декомпозиции: `SkyGuardRepository.kt` (`3 875` LOC), `WalletTab.kt` (`2 500+` LOC), `FlightsTab.kt` (`1 960+` LOC).
  - В `verify-packages.py` стоит добавить проверку SHA-256 трёх копий `visa-rules.json`.
  - В `ApiKeysBackup.kt:209-231` есть затенённая неиспользуемая копия `plainCreateLauncher` (под чистку при доработке вкладки ключей тестеров).
