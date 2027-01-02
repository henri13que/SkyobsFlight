# SkyObs · Единый реестр стабилизации A–H и протокол передачи на приёмку Codex

Дата фиксации: **2027-01-02**
Платформенные версии кандидата:
- **Android Pro** (`com.skyguard.flight`): **`4.0.53`** (`versionCode = 453`)
- **Android Google Play** (`com.skyobs.flight`): **`4.0.53`** (`versionCode = 453`)
- **Web / PWA / Telegram Mini App / Бот**: **`1.4.5`** (`skyobs-shell-v1.4.5-*`)
- **iOS Capacitor 7** (`com.skyobs.flight`, App ID `6855140441`): **`1.0.1`** (подготовка Build #7)

Базовые коммиты для сверки:
- До стабилизации `4.0.53` (после PR #85): `f72081a031179e32a917c2a536dc6579eafeb52e`
- До волн A–H (после PR #92): `860ec400ba5737fc31340c5378a8d0dadf8bcfc9`
- Объединённый диапазон волн A–H: **PR #86–#118** (33 PR в `main`, без прямых коммитов в `main`).

---

## 1. Единый реестр всех замечаний A–H

Условные статусы:
- **Исправлено и проверено** — исправление в `main`, подтверждено автоматическими регрессионными тестами / CI / Playwright.
- **Исправлено, требует проверки на устройстве** — код и автоматические проверки зелёные, но финальное подтверждение поведения ОС требует физического устройства или macOS-сборки.
- **Контроль (PASS)** — исходный контрольный сценарий без дефекта, сохранён и закреплён регрессионным тестом.
- **Не воспроизводится / уже закрыто ранее** — подтверждено на актуальном `main` до отдельной задачи и закреплено тестом.

### Пре-волны стабилизации `4.0.53` / iOS (PR #86–#92)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **S01** | Уведомления отмены броней iOS (`freeCancelUntil`/`bookingStatus`), хронологическая очередь 48, сериализация | iOS, Web, Android | Исправлено, требует проверки на устройстве | Несовпадение полей `cancelUntil`/`status` и обрезка первых 48 без сортировки → единый контракт + сортировка по времени + сериализация | PR #86 (`7a3cb6a`) | `ios-pwa.test.mjs`, `trip-events.test.mjs` | Проверка системной доставки iOS в фоне; откат `git revert` |
| **S02** | Fail-closed квота VariFlight MCP (Web + Android `counterLock`) и паритет Play | Android Pro/Play, Web, iOS | Исправлено и проверено | Гонки и обход по `force` → атомарный `RequestBudgetInterceptor` + кросс-вкладочный lock Web | PR #87 (`3cadea5`) | `variflight.test.mjs`, `VariFlightBudgetTest.kt` | Низкий; откат `git revert` |
| **S03** | Единый ключ `skyobs.tripEvents.v1`, честные ошибки записи Web, атомарные вложения Android | Android Pro/Play, Web, iOS | Исправлено и проверено | `skyobs_trip_events_v1` ≠ `skyobs.tripEvents.v1`, ложный успех при квоте → единый `STORAGE_KEYS`, `writeLocalItem`, `.tmp + fd.sync()` | PR #88 (`bcf8769`) | `storage-reliability.test.mjs`, `TripEventsTest.kt` | Проверка на iOS после очистки WebView; откат `git revert` |
| **S04** | Единый контракт `.skyobs-wallet` во всех точках входа, безопасный `merge` по умолчанию | Android Pro/Play, Web, iOS | Исправлено и проверено | Разный состав в Кошельке и Data Hub, тихая замена → единый `wallet-backup-flow.mjs` + `WalletBackup.kt`, предпросмотр + двойное подтверждение `replace` | PR #89 (`3091de1`) | `wallet-backup-flow.test.mjs`, `WalletBackupTest.kt` | Низкий (формат `SkyWal01` совместим); откат `git revert` |
| **S05** | Публичные ссылки iOS (`https://skyobs.fly/`), Share Sheet, принудительный `direct`-транспорт | iOS, Web | Исправлено, требует проверки на устройстве | `capacitor://skyobs.local` в ссылках → `publicAppUrl()`, нативный Share, `direct` без перезапуска | PR #90 (`7bf364c`) | `ios-links-transport.test.mjs` | Проверка нативного Share Sheet на iPhone; откат `git revert` |
| **S06** | Календарные даты броней и Material 3 `DatePickerDialog` | Android Pro/Play, Web, iOS | Исправлено и проверено | Принятие `2027-02-30` и `end < start` → строгая проверка дат + inline-подсказки на 10 языках | PR #91 (`a106089`) | `trip-events-dates.test.mjs`, `TripEventsTest.kt` | Низкий; откат `git revert` |
| **S07** | Apple Keychain (`SkyobsKeychain`), `PrivacyInfo.xcprivacy`, Safe Area, версии `4.0.53 / 1.4.5 / 1.0.1` | iOS, Android, Web | Исправлено, требует проверки на устройстве | Секреты в `Preferences`/нет манифеста → нативный Keychain + проверенная миграция + `PrivacyInfo.xcprivacy` | PR #92 (`860ec40`) | `ios-keychain-ux.test.mjs` | Проверка Keychain в подписанной сборке Build #7; откат `git revert` |

### Волна A · Жизненный цикл рейса (PR #93–#95)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **A-01** | Потеря ответа после добавления посадочного (`rows.includes(row)`) | Web, iOS | Исправлено и проверено | Объект без `id` терялся после `identifyLegs` → устойчивый `id` + `applyAsyncFlightPatch` без воскрешения удалённых | PR #93 (`ee02470`) | `pass-lifecycle-match.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **A-02** | Подмена времени вылета временем посадки + вымышленный прилёт `+2 ч` | Web, iOS, Android | Исправлено и проверено | `boarding` писался в `departure`, создавался фиктивный `arrival` → строгое разделение `boardingTime`/`departure`/`arrivalUnknown` | PR #93 (`ee02470`) | `pass-lifecycle-match.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **A-03** | Изменение расписания нарушает сопоставление | Android Pro/Play, Web, iOS | Исправлено и проверено | Строгое равенство `departure` → 5-шаговый `matchFlightCandidate` (переносы, полночь, диверсия, защита от вчерашнего) | PR #93 (`ee02470`) | `pass-lifecycle-match.test.mjs`, `FlightLifecycleTest.kt` | Низкий; откат `git revert` |
| **A-04** | Преждевременная архивация Web через 1 мин после ETA | Web, iOS (паритет Android) | Исправлено и проверено | Активные/задержанные/диверсия уходили в архив на `ETA+1м` → порт `TripFlightArchive` (`isFlightArchived` / `flightArchiveReason`) | PR #94 (`bece09b`) | `lifecycle-freshness-archive.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **A-05** | Проверка позывных с цифрами (`S7`, `W6`, `W9`, `TK`, `SU6xxx`) | Android Pro/Play, Web, iOS | Исправлено и проверено | Парсинг первой последовательности цифр → единый `parseFlightDesignator` / `radarCallsignsCompatible` с проверкой оператора | PR #95 (`689e1ea`) | `radar-identity-adaptive.test.mjs`, `RadarIdentityTest.kt` | Низкий; откат `git revert` |
| **A-06** | Радарный поиск рейсов «России» `SU6xxx` (`SDM` до `AFL`) | Android Pro/Play, Web, iOS | Исправлено и проверено | Искались только `AFL`/`SU` → приоритет `operationalCallsign → hex → reg → SDM → AFL` | PR #95 (`689e1ea`) | `radar-identity-adaptive.test.mjs`, `RadarIdentityTest.kt` | Низкий; откат `git revert` |
| **A-07** | Скачок координат (телепорт) после 12 минут | Android Pro/Play, Web, iOS | Исправлено и проверено | Проверка отключалась на `>12 мин` → постоянный контроль физически достижимой скорости (`isPhysicallyReachableJump`) | PR #95 (`689e1ea`) | `radar-identity-adaptive.test.mjs`, `RadarIdentityTest.kt` | Низкий; откат `git revert` |
| **A-08** | Устаревший ответ перезаписывает `Отменён`, `Изменён маршрут`, гейт | Web, iOS (паритет Android) | Исправлено и проверено | `mergeFacts` затирал свежий статус/гейт старым снимком → временной контроль по полям + допустимое свежее восстановление | PR #94 (`bece09b`) | `lifecycle-freshness-archive.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **A-09** | `Заход на посадку` не учитывался как departed | Web, iOS, Android | Исправлено и проверено | Локализованные строки вместо этапа → машинный `flightStage` (`APPROACHING` = departed) | PR #94 (`bece09b`) | `lifecycle-freshness-archive.test.mjs` | Низкий; откат `git revert` |
| **A-10** | Расхождение окна багажа (30 vs 35 мин, без `touchdownUtc`) | Android Pro/Play, Web, iOS | Исправлено и проверено | 30 мин vs 35 мин → унифицировано **35 мин** без роста платных вызовов | PR #94 (`bece09b`) | `lifecycle-freshness-archive.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **A-11** | `DIVERTED` прекращал бесплатное радарное наблюдение | Android Pro/Play, Web, iOS | Исправлено и проверено | Диверсия останавливала радар → разделён факт диверсии и завершения, сохранён ограниченный ADS-B (`>=180 с`) | PR #94 (`bece09b`) | `lifecycle-freshness-archive.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |

### Волна B · Батарея, API, Live Updates и уведомления (PR #95–#97, #99)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **B-01** | Адаптивный ADS-B backoff (снижение пустых запросов) | Android Pro/Play, Web, iOS | Исправлено и проверено | 112–176 req/h без сигнала → **13 req/h** (−88…−93%) без потери 0-сек захвата при сигнале | PR #95 (`689e1ea`) | `radar-identity-adaptive.test.mjs`, `acceptance-a-h.test.mjs` | Замер батареи на физическом устройстве; откат `git revert` |
| **B-02** | Таргет-обновление 1 рейса в Android Live Updates (`EXTRA_FLIGHT_ID`) | Android Pro/Play | Исправлено, требует проверки на устройстве | Обновление всех рейсов списка → точечное обновление 1 рейса | PR #96 (`42a0e06`) | `LiveRefreshPolicyTest.kt` | Проверка Doze/OEM на физическом Android; откат `git revert` |
| **B-03** | Сохранение скорых iOS-напоминаний (1..60 с) и дифф-синхронизация без churn от ADS-B | iOS | Исправлено, требует проверки на устройстве | Полный cancel+reschedule на каждом тике → diff-синхронизация (0 записей за 10 тиков ADS-B) + откат при сбое | PR #97 (`73fb19e`) | `ios-reminders-and-web-polling.test.mjs`, `acceptance-a-h.test.mjs` | Проверка системных уведомлений на физическом iPhone; откат `git revert` |
| **B-04** | Предохранитель live-проверок и отключённые источники Web | Web, iOS | Исправлено и проверено | Лишние проверки при отключении → `canExecutePollRequest` + `feedOn` (0 вызовов при отключённых источниках) | PR #97 (`73fb19e`) | `ios-reminders-and-web-polling.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **B-05** | Троттлинг частых возвратов из фона | Web, iOS | Исправлено и проверено | Всплеск запросов при каждом переключении вкладки → `shouldTreatAsAppReturn` (порог 120 с) | PR #97 (`73fb19e`) | `ios-reminders-and-web-polling.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **B-06** | Кросс-вкладочный координатор опроса (2 вкладки = 1 вкладке) | Web | Исправлено и проверено | 224+ req/h при 2 вкладках → `createTabPollCoordinator` (`isLeader` + `tryAcquirePollSlot`): **20 = 20** со сигналом, **13 = 13** без сигнала | PR #97 (`73fb19e`) | `ios-reminders-and-web-polling.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **B-07** | Окно поздней посадки 35 мин в Android Live Updates (`+90 мин` / `arrivalAnchor`) | Android Pro/Play | Исправлено, требует проверки на устройстве | Раннее закрытие Live Update при задержке → полное окно 35 мин | PR #99 (`122dc1e`) | `LiveRefreshPolicyTest.kt` | Проверка на устройстве; откат `git revert` |
| **B-08** | Фазовый будильник `T−20` и приоритет подтверждённого `BOARDING` | Android Pro/Play | Исправлено, требует проверки на устройстве | Пропуск перехода фаз и затирание `BOARDING` → `nextPhaseAlarmBoundaryMs` + приоритет `BOARDING` | PR #96 (`42a0e06`), PR #99 (`122dc1e`) | `LiveRefreshPolicyTest.kt` | Проверка `AlarmManager` на физическом Android; откат `git revert` |
| **B-09** | Полная сигнатура пересадки и ручное разделение | Android Pro/Play | Исправлено и проверено | Потеря контекста стыковки → полная сигнатура пересадки | PR #96 (`42a0e06`) | `LiveRefreshPolicyTest.kt` | Низкий; откат `git revert` |
| **B-10** | Автоотмена idle-воркеров и учёт Power Save Mode | Android Pro/Play | Исправлено, требует проверки на устройстве | Лишние пробуждения без активных рейсов → автоотмена idle + учёт Power Save | PR #96 (`42a0e06`) | `LiveRefreshPolicyTest.kt` | Замер батареи на устройстве; откат `git revert` |

### Волна C · Клиентские ссылки, `/track` и автономный опрос (PR #99, #102–#103)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **C01** (В01) | Потеря последнего гейта при параллельной публикации и `HTTP 409` | Web, iOS, Backend | Исправлено и проверено | Потеря правки в полёте → очередь `pendingPublish`, повтор при `409`, отмена при отзыве/смене владельца | PR #99 (`122dc1e`), PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **C02** (В02) | Устаревание данных на `/track` при `{ same: true }` (через 30 мин) | Web `/track` | Исправлено и проверено | Статический экран без перерисовки → `viewerFreshnessSignature` + локальный таймер перерисовки | PR #99 (`122dc1e`), PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs` | Низкий; откат `git revert` |
| **C03** (В03) | Контроль приватности: очистка PII и вложенных полей `concierge`/`legs` | Web, Backend | Контроль (PASS) | `forClient` + `publicFlight` вырезают PNR, фамилии, места, ключи, заметки на всех уровнях | PR #99 (`122dc1e`) | `client-track-and-sync.test.mjs`, `acceptance-a-h.test.mjs` | Низкий |
| **C04** | Потеря привязки 2-го сегмента после переноса расписания | Web, iOS | Исправлено и проверено | Публикация старого гейта под видом свежего → `rootId`/`followingIds` + явный `staleBinding` на 10 языках + перевыпуск | PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs` | Низкий; откат `git revert` |
| **C05** | Ложное «данные актуальны» на Android при переносе `scheduledInstant` | Android Pro/Play | Исправлено и проверено | Возврат `Boolean` → типизированный `ClientPublishStatus` (`SENT`, `SENT_WITH_STALE_LEG`, `UP_TO_DATE`, `SCHEDULE_OR_ROUTE_CHANGED`, `MISSING_LEG`) | PR #102 (`8f0925a`) | `ClientLinksTest.kt` | Низкий; откат `git revert` |
| **C06** | Пропуск сводки Telegram `T−5 ч` при нулевой квоте внешних API | Backend / Worker | Исправлено и проверено | `daily_cap`/`monthly_cap = 0` блокировали сводку → сводка отправляется с 0 вызовами API и пометкой устаревания на 10 языках | PR #103 (`efc9753`) | `client-track-and-sync.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **C07** | Расхождение срока действия ссылки между UI и сервером | Android Pro/Play, Web, Backend | Исправлено и проверено | Расхождения при задержке → `previewLinkExpiry` 1:1 равен `linkExpiry` | PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs`, `ClientLinksTest.kt` | Низкий; откат `git revert` |
| **C08** | Продолжение опроса `/track` после `HTTP 410` / истечения | Web `/track` | Исправлено и проверено | ~80 лишних чтений/ч → полная остановка `setInterval` и `visibilitychange` при `410` | PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs` | Низкий; откат `git revert` |
| **C09** | Неэкономный опрос отменённых рейсов через OAG | Backend / Worker | Исправлено и проверено | Частый опрос отменённого рейса → редкий шаг 3 ч, макс. 2 проверки (0 после вылета) с возвратом при восстановлении | PR #103 (`efc9753`) | `client-track-and-sync.test.mjs`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **C10** | Подсчёт открытий ссылки при ошибке 1-го запроса | Web `/track`, Backend | Исправлено и проверено | Потеря/дубль счётчика → эфемерный `pageOpenId` (без записи в storage) + D1 `open_seen` | PR #102 (`8f0925a`) | `client-track-and-sync.test.mjs` | Низкий; откат `git revert` |

### Волна D · Посадочные талоны и сохранность штрихкодов (PR #98, #104–#106)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **D01** (Г01) | Обрезка штрихкода до 520 символов и `.trim()` | Android Pro/Play, Web, iOS | Исправлено и проверено | Обрезка 577→520 и удаление хвостовых пробелов → дословное хранение оригинала (проверено до 800+ симв. + пробелы + ZXing) | PR #98 (`397e246`), PR #104 (`077d6b2`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **D02** | Положительный контроль: многосегментный талон через Новый год | Android Pro/Play, Web, iOS | Контроль (PASS) | `2026-12-31 → 2027-01-01` (`M2`/`M3`) сохраняет все даты и сегменты | PR #104 (`077d6b2`) | `data-integrity-barcode-journal.test.mjs`, `acceptance-a-h.test.mjs` | Низкий |
| **D03** | Потеря сегментов `M3`/`M4` после 2 циклов копии | Android Pro/Play, Web, iOS | Исправлено и проверено | `M3` терял 3-й сегмент → подняты лимиты Aztec (1900 Б) / PDF417 (1108 Б), 2 цикла + ZXing round-trip без потерь | PR #104 (`077d6b2`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **D04** | Ограничение нативного QR >213 Б и тихая подмена формата | Android Pro/Play, Web, iOS | Исправлено и проверено | Пустое окно >213 Б / тихая смена формата → полный нативный `qr.mjs` V1–V40 (2 331 Б) + явное предупреждение на 10 языках + доступ к оригиналу | PR #105 (`d271718`) | `data-integrity-barcode-journal.test.mjs`, `qr.test.mjs` | Низкий; откат `git revert` |
| **D05** | Фабрикация неполного штрихкода из текста PDF | Android Pro/Play, Web, iOS | Исправлено и проверено | Обрыв перед `>` давал ложный штрихкод → `bcbpComplete` / `isStructurallyComplete` + `extractPdfFlightHints` (`scannableRaw: ''`) | PR #104 (`077d6b2`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt` | Низкий; откат `git revert` |
| **D06** | Потеря нестандартных талонов Android и тихий пропуск записей | Android Pro/Play, Web, iOS | Исправлено и проверено | Web отбрасывал non-IATA без уведомления → сохранение non-IATA + явный счётчик неимпортируемых до подтверждения (`merge`/`replace`) | PR #106 (`186e603`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt` | Низкий; откат `git revert` |
| **D07** | Канонизация форматов и кодировок PKPass (`QR`/`PDF417`/`AZTEC`) | Android Pro/Play, Web, iOS | Исправлено и проверено | Разнобой имён и потеря `messageEncoding`/форматов Fast Track/Lounge → канонические поля + отдельное хранение оригинала и displayFormat | PR #106 (`186e603`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt` | Низкий; откат `git revert` |
| **D08** | Потеря принадлежности `guestPassIds` при слиянии разных ID | Android Pro/Play, Web, iOS | Исправлено и проверено | Висячий ID и смешение личных/чужих талонов → `passIdRemap` перепривязывает `guestPassIds` и `baggageItems.passId` | PR #106 (`186e603`) | `data-integrity-barcode-journal.test.mjs`, `WalletBackupTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |

### Волна E · Журнал, статистика и большие истории (PR #98, #107–#110)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **E01** | O(N²)-дедупликация на 5 000+ перелётов | Android Pro/Play, Web, iOS | Исправлено и проверено | 12 502 500 сравнений → O(N)-индекс по `day/from/to` (5 000 сравнений, <50 мс) | PR #98 (`397e246`), PR #109 (`8dc5f84`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **E02** | Ложный успех `commitJournalRows` при ошибке записи/undo | Web, iOS | Исправлено и проверено | Ошибки записи/undo/saveCards давали «Импортировано» → честный возврат `ok: false` + откат | PR #98 (`397e246`), PR #107 (`9aa7c44`) | `data-integrity-barcode-journal.test.mjs`, `journal-batch.test.mjs` | Низкий; откат `git revert` |
| **E03** | Двусторонний паритет `.skyobs` (`planned`/`arrivalClock` ↔ `future`/`landing`) | Android Pro/Play, Web, iOS | Исправлено и проверено | Разные имена полей → зеркалирование обоих наборов при экспорте + детерминированный приоритет | PR #107 (`9aa7c44`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt`, `acceptance-a-h.test.mjs` | См. раздел 4 (план отката миграции) |
| **E04** (F02) | Невидимые строки Android в Web-журнале и согласие на трекинг планов | Web, iOS | Исправлено и проверено | Невидимые строки при обновлении → автомиграция `migrateStoredJournalRows` без дублей + явное согласие на локальное отслеживание (0 платных API) | PR #107 (`9aa7c44`) | `journal-batch.test.mjs`, `acceptance-a-h.test.mjs` | См. раздел 4 (план отката) |
| **E05** | Арифметика `minutes` (`NaN`, `"60060"`, отрицательные) | Android Pro/Play, Web, iOS | Исправлено и проверено | Склейка строк/отрицательные искажали `stats` → `safeFlightMinutes` / `hasInvalidRawMinutes` (`1..1440`) | PR #108 (`c776cdc`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt` | Низкий; откат `git revert` |
| **E06** (Д01, F01) | Строгие даты/`landing` (`2027-02-31`, `99:99`) и раздельные ошибки `.skyobs` | Android Pro/Play, Web, iOS | Исправлено и проверено | Принятие невозможных дат и общая ошибка → строгий календарь + номера строк + раздельные ошибки формата/пароля/битых данных на 10 языках | PR #98 (`397e246`), PR #108 (`c776cdc`) | `data-integrity-barcode-journal.test.mjs`, `journal-batch.test.mjs`, `JournalUpdateTest.kt` | Низкий; откат `git revert` |
| **E07** | Отбор кандидатов архива (отменённые и неподтверждённые диверсии) | Android Pro/Play, Web, iOS | Исправлено и проверено | Отменённые и диверсии попадали в готовые → отменённые исключены, диверсии/неподтверждённые требуют подтверждения | PR #110 (`694bfe2`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **E08** | Структурированное поле CSV `Diverted to` без сырого английского в `note` | Android Pro/Play, Web, iOS | Исправлено и проверено | Загрязнение `note` английской строкой → `divertedTo`/`plannedTo` + выбор аэропорта посадки + локализация на 10 языках | PR #110 (`694bfe2`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt`, `acceptance-a-h.test.mjs` | Низкий; откат `git revert` |
| **E09** | Разделение точных дублей и спорных совпадений + режим «Объединить» Android | Android Pro/Play, Web, iOS | Исправлено и проверено | Потеря реального 2-го рейса за день / только «Заменить» на Android → точные дубли vs спорные + безопасный «Объединить» | PR #109 (`8dc5f84`) | `journal-batch.test.mjs`, `JournalUpdateTest.kt` | Низкий; откат `git revert` |

### Волна F · Обновления, восстановление, хранилища и PWA (PR #100, #111–#114)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **F01 / F02** | Соответствуют `E06` и `E04` (см. Волну E) | Android, Web, iOS | Исправлено и проверено | Закрыто в PR #107–#108 | PR #107–#108 | `journal-batch.test.mjs` | Низкий |
| **F03** (Е03) | Полный граф PWA Service Worker (39 ES-модулей + `/credits.txt`), атомарная установка, исключение Capacitor/TMA | Web / PWA | Исправлено и проверено | Неполный `CORE_ASSETS`, удаление чужих кэшей → все 56 ресурсов кэша, откат при сбое 1 модуля, строгий запрет SW в Capacitor и TMA | PR #100 (`336ac3d`), PR #113 (`3690015`) | `sw-graph.test.mjs`, `acceptance-a-h.test.mjs`, Chrome cold-offline | Низкий; откат `git revert` |
| **F04** | Покатегорийное неразрушающее восстановление iOS (`hasAnyLocal`) | iOS | Исправлено, требует проверки на устройстве | Одна тема стирала `Preferences` → покатегорийная сверка `IOS_HYDRATED_CATEGORIES_KEY` + резерв конфликтов `skyobs.ios.recovery.*` | PR #111 (`70f9553`) | `storage-reliability.test.mjs`, `acceptance-a-h.test.mjs` | Проверка на физическом iPhone после очистки WebView |
| **F05** | Защита ранних `writeLocalItem`/`removeLocalItem` и частичного сбоя фонового sync iOS | iOS | Исправлено, требует проверки на устройстве | Ранние записи ставили sentinel и удаляли негидратированное → запрет sentinel из обычной записи + выборочная догидратация | PR #111 (`70f9553`) | `storage-reliability.test.mjs` | Проверка на физическом iPhone |
| **F06** | Удаление устаревшего `skyobs_trip_events_v1` строго после обратного чтения нового | iOS | Исправлено и проверено | Риск потери при прерывании переноса → удаление только после верификации и в `Preferences`, и в `localStorage` | PR #111 (`70f9553`) | `storage-reliability.test.mjs`, `acceptance-a-h.test.mjs` | Низкий |
| **F07** | Лимит 512 КиБ по UTF-8 байтам и атомарное крупное зеркало `Directory.Data` на iOS | iOS | Исправлено, требует проверки на устройстве | Проверка по UTF-16 `.length` (600 КБ кириллицы проходили) → `utf8ByteLength` + проверенная запись в `Directory.Data/skyobs-large-mirror/` + статус защиты на 10 языках | PR #113 (`3690015`) | `storage-reliability.test.mjs` | Проверка на физическом iPhone с крупным архивом >512 КиБ |
| **F08** | Fail-closed защита от перезаписи при сбое резервирования повреждённых записей | Android Pro/Play, Web, iOS | Исправлено и проверено | Повреждённые записи могли теряться при сбое сохранения копии → блокировка перезаписи при сохранении чтения исправных | PR #112 (`99146b8`) | `storage-reliability.test.mjs`, `ReliabilityTest.kt` | Низкий; откат `git revert` |
| **F09** | Переполнение >50 повреждённых записей (`*-damaged-raw` / `damaged_raw_*`) | Android Pro/Play, Web, iOS | Исправлено и проверено | Потеря хвоста >50 записей → блокировка перезаписи + сохранение необработанного оригинала в экспорт + 10 языков | PR #112 (`99146b8`) | `storage-reliability.test.mjs`, `ReliabilityTest.kt` | Низкий; откат `git revert` |
| **F10** | Безопасная миграция секретов Android при сбое Keystore/расшифровки | Android Pro/Play | Исправлено и проверено | Миграция помечалась завершённой при ошибке чтения → `SecretReadResult` (`Absent`/`Present`/`ReadError`), отложенная миграция до исправного чтения | PR #114 (`e48f2a3`) | `ReliabilityTest.kt` | Проверка на физическом Android при обновлении |
| **F11** | Контрольные сценарии восстановления iOS | iOS | Контроль (PASS) | Оба контрольных сценария сохранены и подтверждены тестом | PR #111 (`70f9553`) | `storage-reliability.test.mjs` | Низкий |

### Волны G и H · Интерфейс, доступность и готовность к выпуску (PR #101, #115–#117)

| ID | Тема | Платформы | Статус | До → После | PR / Коммит | Постоянный тест | Остаточный риск / Откат |
|---|---|---|---|---|---|---|---|
| **G01** (Ж01) | Длинные названия городов на карте маршрута (`San Francisco → Frankfurt am Main`) | Web, iOS, Android Pro/Play | Исправлено и проверено (TalkBack/VoiceOver — вручную) | 120/120 обрезаний `.routeMapLabelText` при 150–200%, Android `maxLines=1` → многострочная `.routeMapLegend` под картой (`0` обрезаний) + Android `maxLines=3`, `softWrap=true` + TalkBack-семантика | PR #101 (`184f131`), PR #116 (`1a813a5`) | `map-a11y-wallet-i18n-ios.test.mjs`, Playwright 360-case | Реальный TalkBack/VoiceOver и системный шрифт ОС |
| **G02** (Ж02) | Словарь экспорта/импорта кошелька (`Uvezi Wallet` / `Увези Wаллет`) | Web, iOS, Android | Исправлено и проверено | Остаточная запись `'Import Wallet': 'Uvezi Wallet'` в `i18n-bcsm.mjs` → очищена, 10/10 локалей используют нативное название кошелька | PR #101 (`184f131`), PR #116 (`1a813a5`) | `map-a11y-wallet-i18n-ios.test.mjs`, `ui-audit.test.mjs` | Низкий |
| **G03** | Клавиатурная доступность импорта файлов (`Tab`/`Enter`/`Space`) | Web, iOS | Исправлено и проверено | 11 скрытых `label.fileBtn` (`tabIndex=-1`) пропускались `Tab` → нативные `<button type="button">` с возвратом фокуса при `cancel` (`Tab = 10/10`, `Enter/Space = 2/2`) | PR #116 (`1a813a5`) | `map-a11y-wallet-i18n-ios.test.mjs`, Playwright 360-case | Реальный системный диалог ОС и VoiceOver с аппаратной клавиатурой |
| **G04** | Постоянный `<label>` и `aria-describedby` для поля пароля кошелька | Web, iOS (паритет Android) | Исправлено и проверено | `pwd.labels.length === 0` в Кошельке и Data Hub → постоянные `<label for>` + `aria-describedby` (`labels.length === 1` на 10/10 локалях) | PR #116 (`1a813a5`) | `map-a11y-wallet-i18n-ios.test.mjs`, Playwright 360-case | Замер доступного имени в NVDA/VoiceOver |
| **G05** | Контроль горизонтального переполнения (вкл. заполненную стопку и кнопку восстановления) | Web, iOS | Контроль (PASS) | `widePasses = 0`, `wideCards = 0`, `wideFlights = 0`, `legendClipped = 0` на всех 360 сочетаниях | PR #116 (`1a813a5`) | Playwright filled-deck 360-case | Проверка всех отдельных диалогов на физическом экране |
| **H01** (З01) | Воспроизводимость сборки iOS (`package-lock.json` + `npm ci`) | iOS | Не воспроизводится на `main` (уже закрыто в PR #101) + закреплён тест | `npm install` без lockfile → `ios-capacitor/package-lock.json` + `npm ci --no-audit --no-fund` | PR #101 (`184f131`), проверка PR #117 (`62f7c66`) | `map-a11y-wallet-i18n-ios.test.mjs` | Сравнение двух чистых сборок на macOS-раннере |
| **H02** | Честный верифицируемый откат `.skyobs-wallet` при двойной ошибке | Android Pro/Play, Web, iOS | Исправлено и проверено | `doubleFailure: true` возвращал `rolledBack: true` при потере оригинала → снимок до импорта + обратное чтение каждой операции + `none`/`complete`/`partial` + «Повторить откат» + отложенное зеркало iOS `Preferences` | PR #115 (`7e1167d`) | `wallet-backup-flow.test.mjs`, `WalletBackupTest.kt`, `acceptance-a-h.test.mjs` | Проверка реального `SharedPreferences`/`Preferences` на устройстве при нехватке места |
| **H03** | Локализации системных разрешений iOS (`InfoPlist.strings`) | iOS | Исправлено, требует проверки на устройстве | 8 локалей без `cnr-Latn`/`cnr-Cyrl` → все **10/10 локалей** в `configure-ios.py` (`--verify-lproj`) + документирована матрица системной подстановки iOS | PR #117 (`62f7c66`) | `map-a11y-wallet-i18n-ios.test.mjs`, `configure-ios.py --verify-lproj` | Проверка обоих диалогов разрешений на подписанном iPhone |
| **H04** | Единые предрелизные CI-гейты в `.github/workflows/tests.yml` | CI (все платформы) | Исправлено и проверено | Отсутствовали в `tests.yml` → добавлены `docs/i18n/audit.py`, `sync-asc-metadata.py --validate-only`, `prepare-web.py`, `configure-ios.py --verify-lproj` (4/4 CI зелёные) | PR #117 (`62f7c66`) | `map-a11y-wallet-i18n-ios.test.mjs`, GitHub Actions `web` job | Проверка установки обновления Android Play на физическом устройстве |

---

## 2. Сравнение расхода запросов по источникам (до и после волн A–H)

| Источник / Сценарий | До правок (база аудита) | После правок (`main`, контрольный час / сценарии) | Примечание |
|---|---|---|---|
| **ADSB.lol + adsb.fi** (рейс в полёте, **есть сигнал**, 1 вкладка) | 20–40 req/h | **20 + 0 = 20 req/h** (первое обнаружение `0 с`, свежесть медиана `92 с` / макс. `167 с`) | Без снижения точности |
| **ADSB.lol + adsb.fi** (рейс в полёте, **нет сигнала**, 1 вкладка) | 112–176 req/h | **9 + 4 = 13 req/h** (−88…−93%) | 7 циклов адаптивного backoff за час |
| **ADSB.lol + adsb.fi** (**2 открытые вкладки**, со сигналом / без сигнала) | 224+ req/h (удвоение) | **20 req/h** (сигнал) / **13 req/h** (без сигнала) | 1:1 к 1 вкладке через `createTabPollCoordinator` |
| **Отключённые источники** (`feedOn(id) === false`) | Возможны фоновые утечки | **0 req/h** | Проверено `acceptance-a-h.test.mjs` |
| **OAG** (отменённый рейс в автоопросе) | Непрерывный частый опрос | **≤ 2 проверки** с шагом **3 ч** (0 после времени вылета) | Возврат к 7 мин только при восстановлении |
| **OAG / VariFlight MCP** (автоопрос при 0 подписчиков или `AUTO_POLL_ENABLED=0`) | — | **0 req/h** | Проверено + сохраняется сводка `T−5 ч` при квоте `0` |
| **Web `/track`** после `HTTP 410` / истечения ссылки | ~80 чтений/ч | **0 req/h** | Полная остановка `setInterval` и `visibilitychange` |
| **iOS `LocalNotifications`** (записи очереди за 1 час ADS-B) | Перезапись на каждом тике | **0 записей/ч** | Diff-синхронизация, защита скорых `1..60 с` |
| **Повторный возврат из фона** (<120 с) | Немедленный всплеск запросов | **0 внеочередных запросов** | `shouldTreatAsAppReturn` |

---

## 3. Паритет платформ (Android Pro / Android Play / Web / Telegram Mini App / iOS)

- **Android Pro (`com.skyguard.flight` `4.0.53`)** и **Android Play (`com.skyobs.flight` `4.0.53`)**: единый движок данных, `.skyobs`/`.skyobs-wallet`/`.skyobs-keys`, `WalletBackup.kt` (честный откат `H02`), `FlightRoutePreview.kt` (`maxLines=3`, TalkBack), `ClientLinks.kt` (`ClientPublishStatus`), `ApiSecretStorage.kt` (`SecretReadResult`), `DamagedRecords` (`F08`/`F09`), единый базовый доступ к VariFlight MCP в Play при сохранении границ редакций.
- **Web / PWA (`1.4.5`)**: полный офлайн-граф `sw.js` (56 кэшируемых ресурсов, атомарная установка, холодный офлайн-старт `/` и `/track.html`), `acceptance-a-h.test.mjs`, 11 клавиатурных кнопок импорта, `<label>`/`aria-describedby`, `.routeMapLegend`, `wallet-backup-flow.mjs` (единый для Кошелька и Data Hub).
- **Telegram Mini App (`1.4.5`)**: разделяет код Web, `sw.js` намеренно не регистрируется в активном TMA, ключи поддерживают `Telegram.WebApp.SecureStorage`, публичные ссылки и бот работают на всех 10 языках.
- **iOS Capacitor 7 (`1.0.1`, Build #7)**: общий движок Web + нативный `SkyobsKeychain`, `PrivacyInfo.xcprivacy`, `Directory.Data` для вложений и зеркал >512 КиБ UTF-8, покатегорийная гидратация, отложенное зеркало `Preferences` при восстановлении кошелька, публичные ссылки `https://skyobs.fly/`, `direct`-транспорт, 10 локализаций `InfoPlist.strings`, `package-lock.json` + `npm ci`.

---

## 4. Инструкция безопасного отката (включая данные после миграции)

Все изменения разбиты на атомарные коммиты PR #86–#118 без смены форматов контейнеров (`SkyObs01`, `SkyWal01`, `SkyKey01`).

1. **Откат кода:** любой блок откатывается изолированно через `git revert <commit-sha>` (или диапазоном `git revert` в обратном порядке) без миграции схемы.
2. **Данные после миграции `.skyobs` (`E03`/`E04`):** экспорт зеркалирует ОБА набора полей (`planned`/`arrivalClock` и `future`/`landing`), поэтому старые версии Android и Web читают файлы, созданные кандидатом, без потери планов и времени прилёта. При откате Web-клиента записи в `skyobs-history-1` уже содержат нормализованные `future`/`landing` и остаются читаемыми.
3. **Данные после отката `.skyobs-wallet` (`H02`):** ключ `skyobs.wallet.preRestore.v1` (Web/iOS) и `skyobs_wallet_recovery_v1` (Android) изолированы от 7 основных ключей кошелька; старые версии их просто игнорируют, не повреждая основные данные.
4. **Данные после миграции iOS (`F04–F07`, `S07`):**
   - `SkyobsKeychain` хранит ключи в системном Keychain; при откате на Build #6 пользователь может восстановить ключи из своего зашифрованного `.skyobs-keys`.
   - `skyobs_trip_events_v1` удаляется только после подтверждённого чтения канонического `skyobs.tripEvents.v1`; конфликтующие нативные копии сохраняются под `skyobs.ios.recovery.*`, крупные копии >512 КиБ — в `Directory.Data/skyobs-large-mirror/`.
5. **Повреждённые записи (`F08`/`F09`) и секреты Android (`F10`):**
   - `*-damaged-raw` / `damaged_raw_*` хранятся в отдельных ключах и не мешают старым версиям читать основной список;
   - `ApiSecretStorage` не менял схему шифрования `MasterKey` / `EncryptedSharedPreferences`, отложенная миграция VariFlight полностью совместима в обе стороны.

---

## 5. Разделение проверок и условия допуска к релизу

- **Обязательные 4 проверки CI** (`web`, `android`, `proxy`, `backend`, включая `docs/i18n/audit.py`, `sync-asc-metadata.py --validate-only`, `prepare-web.py`, `configure-ios.py --verify-lproj`, Playwright E2E и `:app:compilePlayKotlin`) должны быть зелёными **строго на финальном SHA кандидата**.
- **Ручные проверки, не выполненные в автоматической среде (требуют устройств / macOS / команды владельца):**
  1. **iOS**: два чистых запуска `.github/workflows/ios-testflight.yml` (`macos-26` / Xcode 26, `Build #7`), проверка `NSCameraUsageDescription`/`NSPhotoLibraryUsageDescription` на физическом iPhone (включая подстановку для `cnr-Latn`/`cnr-Cyrl`), `SkyobsKeychain`, очистка WebView / `Directory.Data`, фоновые локальные уведомления и VoiceOver.
  2. **Android Pro / Play**: установка обновления `4.0.53` поверх `4.0.50`/`4.0.52` на физическом устройстве с проверкой сохранности локальных данных и Keystore, замер батареи и доставка `Live Updates` / `WorkManager` в Doze/Power Save Mode, реальный системный шрифт 150–200% и TalkBack.
  3. **Web / Telegram Mini App**: выкладка `build/skyobs-pages.zip` на `https://skyobs.fly` (после команды владельца), проверка реального диалога выбора файла ОС и NVDA/VoiceOver на заполненном кошельке.
