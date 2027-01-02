# SkyObs · состояние и план следующих шагов

Обновлено **02.01.2027**.

| Платформа | Актуальная версия | Статус на 02.01.2027 |
|---|---|---|
| **Android Pro** (`com.skyguard.flight`) | **`4.0.53`** | Стабилизационные PR #85–#106 (Волны A–D + Аудит A–H) в `main`, все проверки CI (`web`, `android`, `proxy`, `backend`) зелёные; готов к сборке релизного APK и публикации. |
| **Android Google Play** (`com.skyobs.flight`) | **`4.0.53 (453)`** | Готов к сборке подписанного `.aab` и загрузке в Play Console после подтверждения пользователя (Play-компиляция зелёная в CI). |
| **Web / Telegram Mini App / Бот** | **`1.4.5`** | Код в `main`, пакеты `skyobs-pages.zip` и `SkyObs-Web-1.4.5-local.zip` проверены (`verify-packages.py` + полный SW-граф + Playwright E2E + 10 языков); готов к выкладке на `https://skyobs.fly` по команде пользователя. |
| **iOS** (`com.skyobs.flight`, App ID `6855140441`) | **`1.0.1` (подготовка Build #7)** | Завершены все исправления независимых аудитов (Apple Keychain `SkyobsKeychain`, `PrivacyInfo.xcprivacy`, уведомления об отмене, хронологическая очередь, зеркало `Directory.Data`, публичные ссылки `https://skyobs.fly/`, принудительный `direct`-транспорт, нативный Share/QuickLook экспорт, Safe Area, `package-lock.json` + `npm ci`); готов к запуску `.github/workflows/ios-testflight.yml` (Build #7) по команде пользователя. |

---

## Что сделано 02.01.2027 (Волна D · посадочные талоны, сохранность штрихкодов и кошелёк, PR #104–#106)

| Блок | PR | Итог |
|---|---|---|
| **Дословный BCBP, M3/M4 >600 симв. и запрет кода из текста PDF (D01–D03, D05)** | PR #104 | Убран `.trim()` в ручном вводе Android и `WalletBackup.kt`, снят лимит 240 симв. с Fast Track/Lounge, подняты лимиты Web Aztec (1900Б) и PDF417 (1108Б, <=928 кодовых слов), добавлены `bcbpComplete`/`IataBcbpParser.isStructurallyComplete` и `extractPdfFlightHints` (`scannableRaw: ''`) на 10 языках. |
| **Нативный QR V1–V40 и честный UI форматов (D04)** | PR #105 | `qr.mjs` расширен до ISO/IEC 18004 V1–V40 (до 2 331 Б, `ISO-8859-1`/`UTF-8`), убрана тихая подмена формата и пустой контейнер в Web и Android Clean-режиме, добавлены просмотр/копирование оригинала и предупреждение о сканерах в аэропорту на 10 языках. |
| **Нестандартные талоны, канонизация PKPass и перенос `guestPassIds` (D06–D08)** | PR #106 | Web сохраняет non-IATA талоны, предпросмотр импорта показывает точное число неимпортируемых записей на Android и Web, канонизированы `QR`/`PDF417`/`AZTEC` + `messageEncoding`/`pkPassEncoding`/`fastTrackFormat`/`loungeFormat`, внедрена перепривязка `guestPassIds` и `baggageItems.passId` через `passIdRemap`. |

## Что сделано 02.01.2027 (Волна C · клиентские ссылки, `/track` и автоопрос, PR #102–#103)

| Блок | PR | Итог |
|---|---|---|
| **Привязка переносов, паритет Android, `/track` 410 и открытия (C01–C05, C07, C08, C10)** | PR #102 | Усилена очередь публикации (`409`/owner swap), `rootId`/`followingIds` + `staleBinding` на 10 языках + перевыпуск, типизированный `ClientPublishStatus` в Android `ClientLinks.kt`, 1:1 `previewLinkExpiry`, остановка опроса `/track` при `410`/истечении, дедупликация открытий через эфемерный `pageOpenId` + D1 `open_seen`. |
| **Сводка `T−5 ч` при нулевой квоте и политика отменённых рейсов OAG (C06, C09)** | PR #103 | Автономная сводка `T−5 ч` не блокируется `daily_cap`/`monthly_cap` (0 запросов провайдеру, пометка устаревших данных на 10 языках); отменённые рейсы перепроверяются не чаще раза в 3 ч и максимум 2 раза (0 после вылета) с возвратом на 7 мин при восстановлении. |

## Что сделано 02.01.2027 (Эксплуатационный аудит A–H, PR #98–#101)

| Блок | PR | Итог |
|---|---|---|
| **Целостность штрихкодов, `.skyobs` и журнала (Г01, Д01, Е01, Е02)** | PR #98 | Побайтовое сохранение 577+ симв. M2 BCBP + пробелов (QR V1–V40/PDF417/Aztec + ZXing round-trip), строгие даты/время `.skyobs` + номера проблемных строк + частичный импорт, внутрипартийная дедупликация журнала, атомарный `commitJournalRows` без ложного «Импортировано». |
| **Live Updates Android и клиентский трекер `/track` (Б07, Б08, В01–В03)** | PR #99 | Полное 35-мин окно поздней посадки (+90 мин / `arrivalAnchor`), фазовый будильник `T−20` (`nextPhaseAlarmBoundaryMs`), очередь последнего состояния в `syncPublication` (`A1→B12`, revoke, offline), перерисовка `/track` через 30 мин на `{ same: true }`, очистка вложенного PII в `forClient()`. |
| **Полный граф PWA Service Worker и атомарная установка (Е03)** | PR #100 | Все 39 статических ES-модулей `app.mjs`/`track.mjs` в `CORE_ASSETS`, атомарный `Promise.all` с откатом при сбое 1 модуля, удаление только кэшей SkyObs, автопроверка графа в `verify-packages.py` + `sw-graph.test.mjs`. |
| **Доступность меток карты, локализация `wallet.mjs` и `ios-capacitor` lockfile (Ж01, Ж02, З01)** | PR #101 | Несжимаемый код IATA + раскрытие по нажатию и `aria-label` на 10 языках, локализация блока бэкапа и смены выхода в `wallet.mjs`, `ios-capacitor/package-lock.json` + `npm ci`, актуализация документации и отчёта A–H. |

## Что сделано 02.01.2027 (Эксплуатационная стабилизация Волна A + Волна Б, PR #93–#97)

| Блок | PR | Итог |
|---|---|---|
| **Посадочные, разделение времён и матчинг переносов (A-01..A-03)** | PR #93 | Устойчивый `id` + `applyAsyncFlightPatch`, строгое разделение `boardingTime`/вылета/`arrivalUnknown` (+10 локалей «Из документа»), 5-шаговый матчинг переносов через полночь/диверсий/Rossiya без смешения соседних дней. |
| **Архивация Web, защита от устаревших ответов, заход, багаж 35м, диверсия (A-04, A-08..A-11)** | PR #94 | Порт `TripFlightArchive` на Web/iOS, защита `Отменён`/`Изменён маршрут`/гейта от старых снимков, машинные этапы `flightStage` (`Заход на посадку`), единое окно багажа 35 мин без `touchdownUtc`, активный `DIVERTED` на бесплатном ADS-B + возврат/повторный заход/запасной. |
| **Позывные с цифрами, Rossiya SDM, телепорт >12м, адаптивный ADS-B (A-05..A-07, Б-01)** | PR #95 | `parseFlightDesignator`/`radarCallsignsCompatible` (`S7`/`W6`/`W9`/`TK`/`SU6xxx`), приоритет `SDM6xxx`, постоянный контроль скорости/коридора >12 мин, адаптивный ADS-B снизил пустые запросы на 86–92% (112→12, 176→14, 122→17 req/h) без потери захвата. |
| **Android Live Updates таргет-обновление, пересадка, посадка и фоновые воркеры (Б-02, Б-08..Б-10)** | PR #96 | `EXTRA_FLIGHT_ID` обновляет строго 1 рейс из списка 1..50, полная сигнатура пересадки + ручное разделение, приоритет подтверждённого `BOARDING` над `-20 мин`, автоотмена idle-воркеров и учёт Power Save Mode. |
| **iOS diff-напоминания (1..60с), live-проверки Web, возвраты и кросс-вкладочный координатор (Б-03..Б-07)** | PR #97 | Сохранение ожидающих iOS-напоминаний за 1..60с, diff-синхронизация с откатом и без перепланирования от ADS-B, pre-request guard, защита частых возвратов (1–2 req/h вместо 6), кросс-вкладочный координатор (2 вкладки: 224→≤16 req/h). |

## Что сделано 02.01.2027 (Стабилизация `4.0.53` / `Web 1.4.5` / `iOS 1.0.1`, PR #85–#92)

| Блок | PR | Итог |
|---|---|---|
| **Уведомления iOS, дедлайны отмены и приоритет очереди** | PR #86 | Унифицирован контракт `freeCancelUntil` / `bookingStatus` на Android, Web и iOS; хронологическая сортировка до лимита 48, сериализация `syncIosReminders`, перепланирование по всем событиям, 10 языков. |
| **Контроль бюджета VariFlight MCP (Web + Android + Play)** | PR #87 | Fail-closed счётчик MCP на Web (кросс-вкладочная блокировка, честный возврат резерва), атомарное резервирование `RequestBudgetInterceptor` под `counterLock` для всех путей `VariFlightDirectClient` без обхода по `force`, единая доступность базового MCP в Play при сохранении границ Pro. |
| **Хранение iOS, честные ошибки записи Web, атомарные вложения Android** | PR #88 | `storage-io.mjs` (`skyobs.tripEvents.v1`, 20 non-secret ключей, sentinel `skyobs.ios.hydrated.v1`, `Directory.Data` для вложений), устранены ложные успехи при `QuotaExceededError`/`SecurityError`, атомарная запись `.tmp` + `fd.sync()` в `TripEvents.kt`. |
| **Единый `.skyobs-wallet`, безопасное слияние и честность вложений** | PR #89 | `wallet-backup-flow.mjs` + симметрия `WalletBackup.kt`: все 7 категорий во всех точках входа, предпросмотр + `merge` по умолчанию + двойное подтверждение `replace` + откат при ошибке, починен `uiFormat` `%1$d`, 10 языков. |
| **Публичные ссылки iPhone и принудительный `direct`-транспорт** | PR #90 | `publicAppOrigin` / `publicAppUrl` (`https://skyobs.fly/` вместо `capacitor://skyobs.local`), `resolveTransportMode` без перезапуска после импорта `.skyobs-keys`, адаптация UI и ошибок под iOS на 10 языках. |
| **Календарные даты бронирований и `DatePickerDialog`** | PR #91 | Строгая валидация дат и диапазона (`endDate < startDate`), Material 3 `DatePickerDialog` на Android, inline-подсказки без очистки ввода на 10 языках. |
| **Apple Keychain, `PrivacyInfo.xcprivacy`, iPhone UX и релиз `4.0.53` / `1.4.5` / `1.0.1`** | PR #92 | Первый собственный плагин `SkyobsKeychain` (`Security.framework`), безопасная миграция с проверкой чтения, `PrivacyInfo.xcprivacy`, `downloadOrShareFile` для экспорта и офлайн-PDF, Safe Area, [`docs/STORAGE_AND_RECOVERY.md`](STORAGE_AND_RECOVERY.md) и поднятие версий. |

---

## Что сделано 01.01.2027 (PR #71–#84)

| Блок | PR / Версии | Итог |
|---|---|---|
| **Фазы 0–3: MCP, Клиентский хаб, Кругосветка, Power Pack** | PR #71–#74 (`4.0.45`–`4.0.48` / `Web 1.1.0`–`1.4.0`) | Временны́е окна полей и инспектор VariFlight MCP (`tools/list`, лимит 5 000), хаб «Ссылки клиентов» + Zero-Waste автоопрос 24/7 (`0 подписчиков = 0 запросов`) + Pro-консьерж в `/track` и `T−5 ч`, мультимодальный реестр `TripEvents` (бюджет `+3% FX`, пик депозитов, дедлайны отмены, скриншоты), Power Pack (траектория, План Б на 10 языках, ротация борта, памятка прилёта). |
| **Независимая ревизия #1 + живые схемы MCP/SkyLink** | PR #75–#76 (`4.0.49`–`4.0.50` / `Web 1.4.1`–`1.4.2`) | Закрыты все 20 находок первой ревизии; полная совместимость с живым VariFlight Universal MCP (61 инструмент), точными названиями аэропортов SkyLink и почасовой погодой к прилёту. |
| **Монотонность этапов + независимая ревизия #2** | PR #77, #82 (`4.0.51`–`4.0.52` / `Web 1.4.3`–`1.4.4`) | Запрет ложного отката подтверждённых этапов полёта + ограниченная перепроверка (1 резерв за цикл / 15 мин), закрыты все P1–P3 второй ревизии (диверсии, единые признаки вылета/посадки, атомарная рассылка `T−5 ч` в D1, строгий `CRON_SECRET`, Unicode-защита ярлыка карты, санитация погоды, 8-байтовая проверка PNG, `iosScheme: capacitor`, новый `README.md`). |
| **iOS 1.0 TestFlight + App Store Connect API** | PR #78–#80, #83 (`iOS 1.0.0`) | Capacitor 7 + CocoaPods, нативный мост `ios-bridge.mjs` (`CapacitorHttp`, Share, Haptics, Local Notifications), английский по умолчанию + автоопределение 10 языков + 8 `.lproj/InfoPlist.strings`, облачная сборка `macos-26` + `Cloud Managed Distribution`, синк 5 локалей App Store Connect через REST API, Build #6 отправлен на Apple Beta App Review. |
| **Новая графика витрин (Penpot + 104 PNG)** | Play `4.0.52` + App Store `1.0` | Отрисованы и экспортированы (8-bit RGB без альфы): 6 пакетов Google Play (включая 2 нейтральных общебалканских `bcms-Latn` и `bcms-Cyrl`, Feature Graphic `1024×500`, 6 экранов `1080×1920` со стопкой посадочных в фирменных ливреях) и 5 локалей App Store (iPhone Dynamic Island `1206×2622` + iPad Pro 13" `2064×2752`). |
| **Паритет 3 платформ и обзор** | PR #84 | В `AGENTS.md` и шаблоне PR закреплён обязательный паритет **Android ↔ Web ↔ iOS**; обновлён [`docs/Сравнение_платформ_SkyObs.md`](Сравнение_платформ_SkyObs.md). |

---

## Что делаем дальше (приоритетный порядок)

### 1. Утро 02.01.2027 · iOS TestFlight / App Store `1.0` и пост в Telegram
- [ ] Проверить письмо от Apple по статусу **TestFlight Build `1.0.0 (6)`** (как только одобрят — ссылка `https://testflight.apple.com/join/5cNUrmJ4` заработает автоматически).
- [ ] Опубликовать утренний пост в `@leti_deshevle` (тизер либо сразу открытый TestFlight на 100 человек — оба текста отправлены на почту).
- [ ] В App Store Connect → **Конфиденциальность приложения** нажать **«Опубликовать»**, затем на странице `Версия 1.0` выбрать **«Выпустить эту версию вручную»** (Manual Release) и нажать **«Добавить для проверки»** (пока Apple проверяет основную версию `1.0`, тестировщики из TestFlight обкатывают Build #6).
- [ ] Подать заявку в **Apple Small Business Program** (`App Store Connect → Business`, 15% вместо 30%).

### 2. Google Play `4.0.52` и обновление витрины
- [ ] Загрузить подписанный бандл `SkyObs-play-4.0.52.aab` в Google Play Console и вставить release notes на 7 языках (`release-notes.txt`).
- [ ] Обновить графику (6 локализационных пакетов + `app-icon-512x512.png`) и тексты витрины (`store-listing-all-languages.txt`).

### 3. Полировка логотипа (иконки приложения) на всех 3 платформах
- [ ] Выровнять силуэт самолёта на фирменной иконке SkyObs и синхронно обновить на Android (`mipmap-*`, `ic_launcher_foreground.xml`, `ic_skyobs_mark.xml`, `icon-512.png`), Web (`icon.svg`, `apple-touch-icon.png`) и iOS (`icon-1024.png` → Build #7).

### 4. Календарные проверки, монетизация и PR-кампания
- [ ] **05.01.2027:** проверить правило пятилетних паспортов для Нидерландов и Швеции (`visa-rules.json`, Android + Web + iOS).
- [ ] **04–09.01.2027:** собрать фидбэк первых 15–30 iPhone-тестеров → при необходимости докрутить нативную броню Guideline 4.2 (Keychain, AVFoundation-сканер, `.pkpass` Wallet, базовый WidgetKit) и выпустить **`iOS 1.0`** в App Store.
- [ ] **10–15.01.2027:** Контур монетизации #1 — контекстные партнёрки на `/track` (EC261/UK261, eSIM), разовое сопровождение перелёта в `@SkyObsBot` и закрытый набор **Founding Member** (50–100 мест).
- [ ] **Сразу в день выхода `iOS 1.0` в App Store:** запуск международной PR- и медиа-кампании (Show HN, Product Hunt, Reddit, Habr, vc.ru, балканские и европейские СМИ) с готовым Press Kit на 6 языках.
- [ ] **20.06.2027:** полугодовая ревизия 88 визовых правил и 25 хабов Шенгена.

---

## Быстрые команды проверки перед каждым PR

```bash
# Web + i18n + iOS bundle + ASC валидация
node --test skyguard-web/*.test.mjs
python skyguard-web/pages.py && python skyguard-web/verify-packages.py
python ios-capacitor/prepare-web.py && python ios-capacitor/sync-asc-metadata.py --validate-only
python docs/i18n/audit.py

# Android (на машине с 8 ГБ RAM — последовательно с --no-daemon)
./gradlew :app:testDebugUnitTest --max-workers=1 --no-daemon
./gradlew :app:compilePlayKotlin --max-workers=1 --no-daemon
```
