# Хранение данных, резервирование и восстановление SkyObs

Актуально для **Android Pro / Play `4.0.53`**, **Web / Telegram Mini App `1.4.5`** и **iOS Capacitor `1.0.1`**.

---

## 1. Аудит хранения всех 13 категорий данных по платформам

| № | Тип данных | Android (Pro / Play) | Web / Telegram Mini App | iOS Capacitor (`1.0.1`) | Экспорт / перенос | Восстановление после очистки / перезапуска |
|---|---|---|---|---|---|---|
| 1 | **Рейсы (активные)** | `SharedPreferences` (`flights_json`) | `localStorage['skyguard-web-v1']` | `localStorage` + автозеркало в `UserDefaults` (`@capacitor/preferences`) с sentinel `skyobs.ios.hydrated.v1` | `.ics` (календарь) | На iOS восстанавливается из `UserDefaults` только если WebView был очищен iOS; не перезаписывает живые данные и не воскрешает удалённые |
| 2 | **Журнал полётов / Итоги** | `SharedPreferences` (`personal_archive`) | `localStorage['skyobs-history-1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs`** (AES-256-GCM + PBKDF2), CSV | Полное слияние из `.skyobs` без дублей на всех 3 платформах |
| 3 | **Посадочные талоны** | `SharedPreferences` (`boarding_passes_v1`) | `localStorage['skyobs_passes_v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (единый контракт) | Безопасное объединение по умолчанию (`merge`), сохраняются формат штрихкода, отображаемый формат, место, багаж, Fast Track, lounge, PNR, архив |
| 4 | **Гостевые посадочные** | `SharedPreferences` (`guest_pass_ids_v1`) | `localStorage['skyobs.guestPasses.v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (`guestPassIds`) | Объединение множеств (union) без потери связей с талонами |
| 5 | **Багаж** | `SharedPreferences` (`baggage_items_v1`) | `localStorage['skyobs.baggage.v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (`baggageItems`) | Объединение по ID/бирке, при конфликте побеждает более свежая правка |
| 6 | **Авиабилеты** | `SharedPreferences` (`tickets_v1`) | `localStorage['skyobs.tickets.v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (`tickets`, включая `flightDate`, `flightNumber`, `pnr`, `ticketNumber`) | Объединение по ID / номеру билета / PNR |
| 7 | **Карты бизнес-залов (Lounge)** | `SharedPreferences` (`lounge_cards_v1`) | `localStorage['skyobs.loungeCards.v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (`loungeCards`) | Объединение по ID / сервису + коду |
| 8 | **Другие билеты и карточки** | `SharedPreferences` (`travel_wallet_v1`) | `localStorage['skyobs.travelWallet.v1']` | `localStorage` + зеркало `UserDefaults` | **`.skyobs-wallet`** (`travelWalletItems`) | Объединение по ID / типу + названию + коду |
| 9 | **События поездки (отели, поезда, трансферы, авто, финансы, дедлайны отмены)** | `SharedPreferences` (`trip_events_v1`) | `localStorage['skyobs.tripEvents.v1']` | `localStorage` + зеркало `UserDefaults` (`skyobs.tripEvents.v1`, миграция устаревшего `skyobs_trip_events_v1`) | **`.skyobs-wallet`** (`tripEvents`, единый контракт во всех точках входа — Кошелёк и Настройки) | Объединение по ID / содержимому, более свежие правки сохраняются; пересчёт iOS-напоминаний отмены |
| 10 | **Документы и вложения броней (PDF, HTML, EML, PNG/JPG/WebP ≤ 12 МиБ)** | Внутренняя папка `files/trip_docs/` (атомарная запись через `.tmp.<token>` + `fd.sync()` + безопасная замена, удаление старого только после подтверждения) | `IndexedDB` (`skyobs_trip_docs_v1`, store `docs`) | `IndexedDB` + файловое зеркало в Capacitor `Filesystem` (`Directory.Data/skyobs-trip-docs/`, **никогда не пишется в `Preferences`**) | **Метаданные** (`docFileName`, `docMime`) переносятся в `.skyobs-wallet`; сами бинарные файлы **не включаются** в `.skyobs-wallet` (пользователь получает явное предупреждение при экспорте и импорте, а в карточке показывается честный статус «Вложение отсутствует на этом устройстве») | На iOS при очистке IndexedDB файл автоматически восстанавливается из `Directory.Data`; при удалении брони удаляются обе копии. На iOS PDF открываются офлайн через `Directory.Cache` + нативный Share / QuickLook |
| 11 | **Настройки (язык, тема, Clean/Soft, модули, профиль документов, напоминания iOS)** | `SharedPreferences` / DataStore | `localStorage` (`skyobs.lang.v1`, `skyobs-theme`, `skyobs-shape`, `skyobs-modules-v1`, `skyobs_docs_profile_v1`, `skyobs.ios.reminders.v1`) | `localStorage` + зеркало `UserDefaults` | Локально на устройстве | Автоматически переживают очистку WebView на iOS |
| 12 | **Избранные аэропорты и группы поездок** | `SharedPreferences` | `localStorage['skyobs_fav_airports_v1']`, `localStorage['skyobs.tripGroups.v1']` | `localStorage` + зеркало `UserDefaults` | Локально на устройстве | Автоматически переживают очистку WebView на iOS |
| 13 | **Личные API-ключи (BYOK) и счётчики квот** | **Ключи:** `EncryptedSharedPreferences` / Android Keystore (`MasterKey` AES256-GCM). **Счётчики:** `RequestBudgetInterceptor` (`SharedPreferences`, атомарно под `counterLock`) | **Ключи:** `localStorage['skyobs_keys_v1']` + `Telegram.WebApp.SecureStorage` (в TMA ≥ 9.0). **Счётчики:** `localStorage['skyobs.skylink.budget.v1']`, `localStorage['skyobs.vfmcp.budget.v1']` (fail-closed) | **Ключи:** нативный **Apple Keychain** (`SkyObsKeychainPlugin`, `Security.framework`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`) — **не дублируются в `Preferences` и `localStorage`** после подтверждённой миграции. **Счётчики:** `localStorage` + зеркало `UserDefaults` | **`.skyobs-keys`** (AES-256-GCM + PBKDF2, совместим между Android, Web и iOS; на iOS режим транспорта автоматически приводится к `direct`) | На iOS при обновлении со сборки #6 выполняется миграция с проверкой чтения из Keychain до удаления старой копии; при ошибке старая копия сохраняется |

---

## 2. Принцип безопасного восстановления `.skyobs-wallet`

1. **Единый производственный контракт:** и раздел «Кошелёк», и «Настройки → Данные и копии» на Web/iOS вызывают `skyguard-web/wallet-backup-flow.mjs`, полностью симметричный `WalletBackup.kt` на Android.
2. **Валидация до записи:** весь зашифрованный пакет расшифровывается, санитизируется и проверяется до внесения любых изменений.
3. **Предпросмотр до импорта:** пользователь видит число записей в копии, новых, совпадающих, конфликтующих, список отсутствующих категорий и объём удаления при полной замене, а также число отсутствующих на устройстве файлов вложений.
4. **Объединение по умолчанию (`merge`):**
   - пустая категория в копии **никогда не удаляет** существующие данные на устройстве;
   - повторный импорт той же копии идемпотентен (0 дублей);
   - при конфликте (совпадающий ID или бизнес-ключ, но разное содержимое) **автоматически побеждает более свежая правка** (`updatedAt` / `addedAt`);
   - при частичной ошибке записи (например, `QuotaExceededError`) выполняется **проверяемый откат** с обратным чтением каждой затронутой категории. Перед началом записи сохраняется снимок до импорта (`skyobs.wallet.preRestore.v1` на Web/iOS и `skyobs_wallet_recovery_v1` на Android) без перезаписи уже существующего незавершённого снимка. Состояния строго различаются: отмена до записи (`none`), подтверждённый полный откат (`complete`) и неполный откат (`partial` с перечислением категорий, требующих восстановления, и кнопкой «Повторить откат кошелька»). На iOS зеркалирование в `Preferences` выполняется только после подтверждения всех 7 локальных записей или после полного восстановления из снимка.
5. **Полная замена (`replace`)** доступна только по явному выбору кнопки «Полностью заменить» + повторному подтверждению «Подтвердить полную замену».

---

## 3. Архитектура Фазы 2: полный перенос вложений (проектный задел)

Текущий формат `.skyobs-wallet` (v2) намеренно остаётся компактным и быстрым (JSON + AES-256-GCM без раздувания памяти на десятки мегабайт PDF), честно уведомляя пользователя об исключённых вложениях.

Для будущего опционального формата **`.skyobs-archive` (v3, «Полная копия с вложениями»)** предусмотрена следующая схема:
- **Контейнер:** ZIP-архив (без повторного сжатия для JPEG/PNG/PDF, `STORED`) либо потоковый шифрованный контейнер с заголовком версии `SKYOBS_ARCH_V3`, содержащий:
  - `wallet.json` — тот же канонический bundle v2 (100% обратная совместимость со старыми версиями через извлечение);
  - `attachments/manifest.json` — список `{ eventId, fileName, mime, byteSize, sha256 }`;
  - `attachments/<eventId>.bin` — проверенные бинарные файлы с проверкой сигнатуры, лимита 12 МиБ на файл и суммарного лимита 100 МиБ на архив.
- **Шифрование:** общий ключ из пароля пользователя (PBKDF2-HMAC-SHA256 ≥ 210 000 итераций → AES-256-GCM по чанкам 1 МиБ с уникальными IV и AAD, чтобы не держать весь архив в RAM на мобильных устройствах).
- **Импорт:** сначала атомарно применяется `wallet.json` через `merge`/`replace`, затем потоково проверяется `sha256` и атомарно записывается каждое вложение (`saveDocBytes` на Android, `IndexedDB` + `Directory.Data` на iOS), не повреждая уже сохранённые документы при нехватке места.

---

## 4. Локализация системных разрешений iOS (`InfoPlist.strings`) и матрица подстановки

- В бандл iOS (`ios-capacitor/configure-ios.py` → `CFBundleLocalizations` и `*.lproj/InfoPlist.strings`) включаются все **10 локализаций**: `en`, `ru`, `de`, `es`, `hr`, `bs`, `sr`, `sr-Latn`, `cnr-Latn`, `cnr-Cyrl` с обоими ключами разрешений (`NSCameraUsageDescription`, `NSPhotoLibraryUsageDescription`).
- Витрина App Store Connect (`ios-capacitor/sync-asc-metadata.py`) использует 5 поддерживаемых Apple локалей магазина (`en-US`, `ru`, `de-DE`, `es-ES`, `hr`) — это ограничение витрины App Store, не влияющее на 10 встроенных языков интерфейса приложения.
- **Разрешение системного языка на iOS:** текст системных диалогов камеры и медиатеки выбирается самой iOS по списку «Предпочитаемые языки» устройства / настройки языка приложения в iOS Settings (независимо от переключателя языка внутри WebView). Если конкретная версия iOS не сопоставит `cnr-Latn` или `cnr-Cyrl` напрямую (например, при системной локали `sr-ME` / `hr-ME` / `bs-ME`), iOS автоматически подставит ближайший язык из списка `CFBundleLocalizations` (`sr-Latn` / `sr` / `hr` / `bs`), а при отсутствии совпадения — `CFBundleDevelopmentRegion` (`en`).
- Перед публичным релизом в App Store оба системных диалога разрешений и воспроизводимая сборка `npm ci` подлежат проверке на подписанной сборке с macOS/Xcode и физическом iPhone.
