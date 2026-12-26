# SkyObs — Web ↔ Android APK Parity Roadmap

Core rule: **Nothing already working in Web is removed.** Every unique Web capability is preserved and queued for Android APK parity, while Web adopts the visual language, layout, and UX polish of Android APK.

## Stage 1 — Design tokens, typography & cheat-sheet parity (PR #28)
- [x] **Web**: Local `Source Serif 4` + `Mulish` fonts in `skyguard-web/fonts/` (no external CDN, offline & CSP-clean).
- [x] **Web**: Binary asset bundling in `skyguard-web/pages.py` (`apple-touch-icon.png` + `fonts/*.ttf`).
- [x] **Web**: Exact `LightSky` / `DarkSky` palette sync with `Color.kt` (including teal/violet route endpoints `#0B6B63`/`#6B2FB3` and `#5FDCC4`/`#C3A6FF`).
- [x] **Web**: Sharp `0px` architectural geometry matching Android `RoundedCornerShape(0.dp)`.
- [x] **Web**: Highlighted center `Кошелёк` tab + renamed `Табло` → `Аэропорты`.
- [x] **APK**: Added **«Какой файл за что отвечает?»** cheat-sheet inside `SettingsHub` (`DataSection`), matching Web `#dataHub`.

## Stage 2 — Flight card & route map parity
- [ ] **Web**: Airline-colored header banner (`CarrierPalette` / `airlineBrand`) on each flight card + menu actions.
- [ ] **Web**: Collapsible accordions inside flight cards (`Погода`, `Воздушное судно`, `Наблюдения`, `Источники и изменения`, `История`).
- [ ] **Web**: Enlarged route map canvas with crisp teal/violet labels matching `FlightRoutePreview.kt`.

## Stage 3 — Unified SettingsHub & API key probe parity
- [ ] **Web**: Single tabbed Settings Hub uniting `#builder`, `#keys`, `#dataHub`, `#directory` without jumping between stacked dialogs (preserving all existing IDs).
- [ ] **Web + APK**: Built-in **«Проверить ключ»** probe request right inside API key settings for every provider.

## Stage 4 — Wallet deck & Web-only → APK backlog
- [ ] **Web**: `WalletPassDeck`-style stacked boarding passes with airline gradient & double-tap `QR / PDF417 / Aztec` toggle.
- [ ] **APK**: Verify explicit `Светлая / Тёмная` theme override persists cleanly across foldable display switches (Motorola Razr).
- [ ] **APK**: One-button unified **«Импортировать файл»** auto-detecting `.skyobs`, `.json`, `.skyobs-wallet`, `.skyobs-keys`, `.csv`.
- [ ] **APK**: Keep `skyobs.fly` PWA links & `@SkyObs_bot` bilingual RU/EN notifications in sync.
