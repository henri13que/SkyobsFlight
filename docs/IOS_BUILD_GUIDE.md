# SkyObs iOS — PWA и сборка через Capacitor (macOS / Xcode)

SkyObs Web (`skyguard-web/`) выровнен по функционалу и дизайну с Android (`app/`) и подготовлен к двум способам работы на iOS:

1. **PWA «На экран Домой» (работает уже сейчас, без App Store):**
   - Safari → `Поделиться` → `На экран «Домой»`.
   - Service Worker (`sw.js`) кеширует статическую оболочку, шрифты, справочники (`catalog.json`, `visa-rules.json`) и модули кошелька; сохранённые рейсы и посадочные талоны (QR / PDF417 / Aztec) открываются **полностью офлайн в авиарежиме**.
   - Живые запросы (`/api/v1/*` и сторонние API) никогда не кешируются Service Worker'ом.
   - Учтены `viewport-fit=cover`, `env(safe-area-inset-top/bottom)` (Dynamic Island / Home Indicator) и динамический `theme-color`.

2. **Нативная iOS-сборка через Capacitor (`ios-capacitor/`):**

### Требования (на macOS)
- macOS + Xcode 16+ (Command Line Tools + CocoaPods / SwiftPM)
- Node.js 20+ и Python 3.10+
- Apple Developer Account (для TestFlight и App Store)

### Сборка с нуля
```bash
cd ios-capacitor
npm install
npm run ios:init      # собирает build/ios-web из skyguard-web и создаёт ios/
npm run ios:open      # открывает проект в Xcode
```

### Обновление после правок `skyguard-web/`
```bash
cd ios-capacitor
npm run ios:sync
```

### Обязательные ключи в `ios/App/App/Info.plist` перед TestFlight / App Store
- `NSCameraUsageDescription` — «Сканирование штрих-кодов посадочных талонов и MRZ паспорта на устройстве (данные не отправляются).»
- `NSPhotoLibraryUsageDescription` — «Импорт скриншотов и PDF посадочных талонов и броней.»
- `ITSAppUsesNonExemptEncryption` = `NO` (используются только стандартные HTTPS и локальное шифрование WebCrypto для файлов резервных копий `.skyobs` / `.skyobs-wallet` / `.skyobs-keys`).

### Безопасность и паритет
- `prepare-web.py` переиспользует белый список файлов из `skyguard-web/pages.py`, проверяет все импорты ES-модулей и исключает серверные файлы (`server.mjs`, `gateway.mjs`, `bot.mjs`, `.env`, тесты).
- **Apple Keychain (`SkyobsKeychain`) и Privacy Manifest (`PrivacyInfo.xcprivacy`):** начиная с `1.0.1`, личные API-ключи (BYOK) хранятся в нативном Apple Keychain через собственный плагин `ios-capacitor/plugins/skyobs-keychain` (`Security.framework`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`) и не дублируются в открытых `Preferences` / `localStorage`. Совместимость зашифрованных бэкапов `.skyobs`, `.skyobs-wallet` и `.skyobs-keys` между Android, Web и iOS полная; экспорт файлов и офлайн-просмотр PDF на iPhone выполняются через `Directory.Cache` + нативный Share / QuickLook Sheet.
- Подробная таблица хранения и восстановления всех 13 категорий данных: [`docs/STORAGE_AND_RECOVERY.md`](STORAGE_AND_RECOVERY.md).

### Облачная сборка TestFlight без Mac (GitHub Actions)
- **Сборка и загрузка `.ipa`:** `.github/workflows/ios-testflight.yml` (раннер `macos-26` / Xcode 26 SDK, запасной `macos-26-intel`, версия по умолчанию `1.0.1`).
  - Конфигурирует `ios-capacitor/configure-ios.py`: `iosScheme: "capacitor"`, `CFBundleDevelopmentRegion = en`, `CFBundleLocalizations`, 8 физических `.lproj/InfoPlist.strings`, `PrivacyInfo.xcprivacy` и непрозрачную иконку `1024×1024` RGB (`icon-1024.png`), а также проверяет синхронизацию локального пода `SkyobsKeychain`.
  - Автоматическая облачная подпись через **Apple Cloud Managed Distribution** (`-allowProvisioningUpdates` + ключ App Store Connect API `.p8` из GitHub Secrets: `APPLE_TEAM_ID`, `ASC_KEY_ID`, `ASC_ISSUER_ID`, `ASC_KEY_P8`).
- **Синхронизация витрины и TestFlight через REST API:** `.github/workflows/ios-asc-metadata.yml` (`ios-capacitor/sync-asc-metadata.py`).
  - Идемпотентно синхронизирует метаданные App Store и TestFlight на 5 витринных локалях (`en-US` основной, `ru`, `de-DE`, `es-ES`, `hr`), управляет внешней группой `SkyObs Public Beta` и умеет отправлять актуальную сборку на Beta App Review (`submit_beta_review=true`).
  - Локальная проверка без секретов: `python ios-capacitor/sync-asc-metadata.py --validate-only`.
- **Требования Apple App Store Connect к скриншотам (2026/2027):**
  - Все PNG/JPEG строго 8-bit RGB **без альфа-канала (`ColorType: 2`)**.
  - Обязательный iPhone (`iPhone с Dynamic Island · средний дисплей`): **`1206 × 2622 px`** (или `1179 × 2556 px`).
  - Обязательный iPad (при `TARGETED_DEVICE_FAMILY = "1,2"`): **`iPad · Дисплей 13 дюймов`** — **`2064 × 2752 px`**.
  - Верхний блок `Заголовок | Результаты поиска` — необязательный промо-заголовок, не скриншоты.
