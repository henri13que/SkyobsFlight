# SkyObs · Актуальное ревью и сравнение платформ (Android vs Web) — 23.12.2026 (после `77c14c9`)

**Актуальный срез кодовой базы (`origin/main` = `77c14c9`):**
- **Android (`4.0.11 (411)`):** **`133` Kotlin-файлов, `33 758` строк**, **`60` файлов юнит-тестов**, паритет локализации **`RU=1303 EN=1303`** (`0` пропусков, `0` лишних).
- **Web (`TEST 1.0.2`):** **`34` `.mjs`-модуля, `10 445` строк**, **`19` тест-файлов (`127/127 pass`)**, `verify-packages.py` → **`Pages and portable Node distribution OK. 40 45`** (включая побайтовую сверку SHA-256 всех 3 копий `visa-rules.json`).
- **Артефакты (свежие от `77c14c9`):**
  - `build/skyobs-pages.zip`: **`715 195` Б**, SHA-256 `88E904CB0177D411D22FAC1F9D6BB1105B945FE5FFBCBCCD6A34F09640ADEAA6` *(40 файлов)*
  - `build/SkyObs-Web-1.0.2-local.zip`: **`715 468` Б**, SHA-256 `2532737EC13F8E8C84FD1C47EC7EB356084EA26B3DE8D59A076E2045F1A3A20E` *(45 файлов)*
  - `SkyObs-v4.0.11-arm64-debug.apk`: **`130 321 213` Б**, SHA-256 `8B9AED6A3E6F59247137E743CBD69CCCC5939FB3CC18B0C7BB701AD12185A15C` *(установлен на Motorola `192.168.1.60:36453`)*
- **Прод Cloudflare Pages:** деплой **`509bbee2-79e0-4a73-92f0-2eb057a9c4da`** (`production`, `success`) — секрет **`AGENT_HASH`** обновлён и работает (создание/открытие ссылок подтверждено). Свежий архив с окном `#dataHub` готов к следующей загрузке.
- **Домены:** `https://skyobs.fly/` и `https://skyobs.pages.dev/` (оба `200 OK`; дефолтные ссылки до публичного релиза остаются на `skyobs.pages.dev`).

---

## 1. Сравнительная таблица функционала: Android vs Web

| Раздел / Функция | Android (`4.0.11`) | Web (`TEST 1.0.2`) | Статус паритета |
| --- | --- | --- | --- |
| **Рейсы и статусы** | Живые статусы, задержки, гейты, терминалы, стойки, лента багажа, пересадки с MCT-риском, даталайн UTC-сортировка и бейджи | Те же ключевые поля, пересадки, `BeforeBoarding`, клиентский просмотр `/track#<token>`, мультисегментные ссылки | **Паритет по ядру** *(на Android дополнительно виджеты и пуши)* |
| **Диагностика ошибок источника статуса** | `statusAttemptedAt` + `statusErrorDetail` (HTTP-код / причина OAG и AeroDataBox, `Попытка <дата время>`) | `autoRefreshStatuses()` и ручное обновление пишут время попытки и HTTP-код/ошибку сети в `checksByFlight` | **Паритет** *(новое 23.12)* |
| **Позиция борта (ADS-B / OpenSky)** | `adsb.lol` → `opendata.adsb.fi` (`adsbFiBlocked`, без ложного `network` при `429` после пустого `200 OK`), `fl_sig_quota`, `rr_lat`/`rr_lon`, **радиус `approx`** на `FlightRoutePreview`, ранний триггер посадки (`-35 мин`, AGL) | `adsb.lol` → `opendata.adsb.fi` (`adsbFiBlocked`, без ложного `network`), `rr_lat`/`rr_lon`, **радиус `approx`** на мини-карте `routes.mjs`, триггер посадки | **Полный паритет** *(новое 23.12)* |
| **Режим агента: кнопка «Усилить данные»** | В окне `Доступ к рейсу` (`ClientLinks`, **только** при активной ссылке): умный каскад `OAG/AeroDataBox → VariFlight (ручной обход автоокон) → ADS-B` строго по дырам + локальный счётчик вызовов **`VariFlight`** | Нет (нет прямого прокси VariFlight в публичной сборке) | **Плюс Android** *(осознанно для платных кредитов агента)* |
| **Уведомления и виджеты** | Android 16/17 Live Updates (`ProgressStyle` + `semanticStyle` + опциональный `MetricStyle`), чистые алерты (было → стало для выхода/терминала), `SkyGuardFlightWidget`, `SkyGuardTransferWidget`, `SkyGuardCoverWidget` | Telegram-уведомления (`/api/v1/auto-poll`, OAG-only, `[T-3ч … взлёт]` + 1 прилёт + Росавиация) | Разные каналы платформы |
| **Кошелёк — стопка карт и семейные `×N`** | Стопка Apple/Google Wallet-стиль (`spring`-раскрытие), `HorizontalPager` + точки для семейных билетов `×N`, автоархив завершённых | Группировка по рейсу (`groupPassesByFlight`), цветные корешки с **`×N`**, переключатель пассажиров, автоархив завершённых (> 1 ч) | **Почти полный паритет** *(в Android плавнее `spring`/свайп)* |
| **Кошелёк — правила посадки (`≈HH:mm`)** | Официальные правила 15+ авиакомпаний/хабов (`B2`, `W6/W9`, `FR/RK`, `U2`, `G9`, `JU`, `FZ`, `DP`, `U6`, `SIN`, широкофюзеляжные, внутренние) | Вынесены в `boarding-rules.mjs` (`computeBoardingDeadlines`), подключены в плитку посадки **и** в живую строку `BeforeBoarding` | **Полный паритет** *(новое 23.12)* |
| **Кошелёк — `Fast Track` и lounge-карты** | Зелёные кнопки, заблюренный код (`10.dp → 0.dp`) с раскрытием по тапу, быстрая привязка из `LoungeKey / VAC / PP`, сканер | Зелёные кнопки `✓ Fast Track` / `✓ Lounge`, заблюренный QR (`filter: blur(7px)`) по клику, привязка из `skyobs.loungeCards.v1` (совместимость `rawValue` / `payload`) | **Полный паритет** *(в Android дополнительно камера/PDF417/Aztec)* |
| **Кошелёк — форматы штрихкода** | `QR / PDF417 / Aztec` двойным тапом | Только генерация SVG **`QR`** (чтение всех трёх форматов при импорте фото) | Проседание Web |
| **Кошелёк — импорт PDF и скриншотов** | `PdfRenderer` (24 стр.) + ML Kit Barcode + ZXing + **ML Kit OCR** + камера + «Поделиться → SkyObs» | `.pkpass` (паритет) + текстовый PDF (`FlateDecode`) + **встроенные JPEG QR из PDF** (`extractEmbeddedJpegsFromPdf`, без внешних CDN) | Частичный паритет *(чисто векторные QR в PDF и OCR вокруг фото остаются только в Android)* |
| **Кошелёк — расшифровка IATA BCBP** | Полная (RU и EN): статус пассажира, тип пассажира, проверка документов (`0/1/2`), источник регистрации/оформления, тип документа, валидатор `235 → Turkish Airlines` | Полная (RU): `bcbpPassengerStatusRu`, `bcbpPassengerDescriptionRu`, `bcbpDocCheckStatusRu`, `bcbpSourceRu`, `bcbpDocTypeRu`, валидатор `235 → Turkish Airlines` | **Полный паритет по логике** *(новое 23.12)* |
| **Багаж и бирки (LP10)** | `BaggageModels.kt` + `BaggageSection.kt`: нормы (`2x23KG`, `NIL`, `50LB`, `1P/2P`), 20+ перевозчиков, **10-значные бирки IATA LP10** + **сканер Code 128**, статусы в 1 тап, вес, **локальное фото бирки** (`noBackupFilesDir`) | `baggage.mjs` + секция «Багаж и бирки» в `wallet.mjs`: те же нормы, 20+ перевозчиков, LP10-расшифровка, статусы в 1 клик, вес, заметки *(без камеры/фото бирки)* | **Почти полный паритет** *(новое 23.12)* |
| **6 категорий тревел-кошелька** | Фильтры, добавление, редактирование, удаление, QR-скан из фото/PDF, `ACTION_DIAL`, предупреждение приватности | Фильтры, добавление, редактирование, удаление, **QR-скан из фото/PDF** (включая JPEG QR из PDF), `tel:` | **Полный паритет** *(новое 23.12)* |
| **Зашифрованный бэкап** | `.skyobs` **`schemaVersion = 6`** (включает `baggageItems`, `travelWalletItems`, `profileLoungeCodes`, совместим с `1..5`) + **`.skyobs-wallet`** (`SkyWal01`, телефон ↔ ПК) | `.skyobs` (журнал) + **`.skyobs-wallet`** (`SkyWal01`, багаж, лаунж-карты, 6 категорий — побайтно совместим с Android) | **Полный паритет по кошельку и багажу** *(новое 23.12)* |
| **Аэропорты, погода, Росавиация** | Esri/OSM, `DaylightTimeline`, Open-Meteo (5 дней, `AQI`/`PM2.5`/пыльца), Росавиация `@favt_info`, локализованные хелперы ветра/AQI | Esri + OSM, `DaylightTimeline`, 5 дней Open-Meteo, Росавиация на вылетах РФ + **индикатор свежести сводки** (`обновлено … / устарело`) | **Высокий паритет** |
| **Визы и MRZ (выключен по умолчанию)** | `88` правил РФ + `25` хабов Шенгена, ML Kit фото MRZ, **яркий изумрудный тогл `ON/OFF`**, дисклеймер | Та же база `88` + `25`, текстовая проверка MRZ, **яркая акцентная плитка в `Мой SkyObs`**, дисклеймер | **Паритет по правилам** *(обновлено `77c14c9`)* |
| **Окно агентских ссылок** | Сводка, пилюли статуса, `Усилить данные` + счётчик `VariFlight`, сворачиваемые блоки (`AgentFoldCard`), карточки ссылок с копированием/шарингом/отзывом и **скрытым** блоком `Сообщение и контакт` | Мета-бар, сворачиваемые `<details class="agentFold">` для сегментов/создания/маршрутов, карточки `.agentLinkCard`, счётчик открытий в заголовке и скрытые `Сообщение и контакт` | **Полный паритет UX** *(новое `77c14c9`)* |
| **Единый центр «Настройки / Данные»** | `Данные` объединяет JSON (`schemaVersion = 6`), `.skyobs-wallet`, `.skyobs`, `.skyobs-keys`; `Общие` (с пояснением метрик Android 17); `Источники` без дубля ключей; `Ключи` со счётчиком `VariFlight` | Иконка + окно **`Данные и копии` (`#dataHub`)** + единая полоса `.settingsHubTabs` (`Модули`, `API и ключи`, `Данные и копии`, `Справочник`, `Ссылки`) во всех 4 диалогах | **Высокий паритет** *(новое `77c14c9`)* |
| **Экспорт / бэкап (`.skyobs`, `.skyobs-wallet`)** | `.skyobs` v6 (JSON, багаж + кошелёк), `.skyobs-wallet` (`SkyWal01`), `.skyobs` журнал (`takeIf(isNotBlank)` для пустого `clock`), `.skyobs-keys` | `.skyobs` (исправлен баг с пустым `clock`/`arrivalClock`), `.skyobs-wallet` (статус внутри вкладки Кошелёк + `#dataHub`), `.skyobs-keys` | **Полный паритет по шифрованным копиям** *(исправлено `77c14c9`)* |
| **Локализация (RU / EN)** | **`RU=1302 EN=1302`** (`0` пропусков), включая `JournalDialogs.kt`, `OpenMeteoWeather.kt`, `BaggageSection.kt`, `WalletBackup.kt` | Новый базовый **`i18n.mjs`** + переключатель **`RU / EN`** в шапке `Кошелька` (`localStorage`) | Частичный паритет *(Web пока переведён частично — шапка, багаж, скан QR)* |
| **Защита бэкапов и секретов** | `backup_rules.xml` / `data_extraction_rules.xml` исключают API-ключи, `docs_profile`, `travel_wallet`, `baggage`; есть `app/proguard-rules.pro` | Нет захардкоженного `AGENT_HASH`, `verify-packages.py` проверяет SHA-256 3 копий `visa-rules.json` и CSP | **Высокий уровень** |

---

## 2. Как изменился техдолг (декомпозиция 23.12.2026)

| Файл | Было | Стало | Что вынесено |
| --- | ---: | ---: | --- |
| `ui/WalletTab.kt` | `2 624` LOC | **`1 514` LOC** | `WalletDeckAndScanner.kt`, `WalletBarcodeComponents.kt`, `BaggageSection.kt` |
| `SkyGuardRepository.kt` | `3 879` LOC | `3 898` LOC *(+новые `boostFlightData`, `variFlightUsage`, `baggageItems`)* | `WeatherParsers.kt`, `AirportRegistryParsers.kt`, `FlightBoost.kt`, `BaggageModels.kt`, `WalletBackup.kt` |
| `ClientLinks.kt` | `471` LOC | **`822` LOC** | Структурированные `AgentFoldCard`, `AgentPill`, `AgentUrlCard`, обновлённый `AgentDashboard` |
| `skyguard-web/app.mjs` | `1 742` LOC | **`1 869` LOC** | Выделены `baggage.mjs`, `boarding-rules.mjs`, `i18n.mjs`, добавлен `setupSettingsHub()` |
| `skyguard-web/wallet.mjs` | `1 081` LOC | `1 395` LOC *(+стопка, `×N`, Fast Track, lounge, багаж, `.skyobs-wallet`, QR-скан)* | `baggage.mjs`, `boarding-rules.mjs`, `i18n.mjs` |
| `skyguard-web/agent.mjs` | `639` LOC | **`678` LOC** | Сворачиваемые блоки `.agentFold`, карточки `.agentLinkCard`, мета-бар и счётчики открытий |

---

## 3. Что честно осталось на будущее (не блокеры)

1. **Web — чисто векторные QR в PDF** (без встроенного JPEG) и OCR текста вокруг кода на скриншотах (для этого потребуется локальный `pdf.js` / лёгкий OCR).
2. **Web — генерация `PDF417 / Aztec`** (сейчас чистый SVG всегда рисуется как QR).
3. **Web — полное покрытие `i18n.mjs` (EN)** по вкладкам `Рейсы`, `Аэропорты`, `Поиск`, `Итоги`.
4. **Android — `Icons.AutoMirrored.Outlined.OpenInNew`** в `BaggageSection.kt:138` (мелкий deprecated warning).
5. **Android — дальнейшая разгрузка `SkyGuardRepository.kt`** (вынести `BackupRepository` и `BoardingPassRepository` в отдельные классы).
6. **Отложено до публичного релиза (через несколько месяцев):** `AGENT_HASH` и деплой `skyobs-pages.zip` на прод, `OAG_KEY` + `cron-favt`, Telegram-бот, `www.skyobs.fly`, переключение дефолтных URL на `https://skyobs.fly/`, постоянный release keystore и полный R8 на `com.skyguard.flight.**`.
