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
- Все ключи пользователя (BYOK) и данные хранятся локально на устройстве; совместимость бэкапов `.skyobs`, `.skyobs-wallet` и `.skyobs-keys` между Android, Web и iOS полная.
