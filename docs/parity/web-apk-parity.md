# SkyObs — Web ↔ Android APK Parity Roadmap

Core rule: **Nothing already working in Web is removed.** Every unique Web capability is preserved and queued for Android APK parity, while Web adopts the visual language, layout, and UX polish of Android APK.

## Stage 1 — Design tokens, typography & cheat-sheet parity (PR #28)
- [x] **Web**: Local `Source Serif 4` + `Mulish` fonts in `skyguard-web/fonts/` (no external CDN, offline & CSP-clean).
- [x] **Web**: Binary asset bundling in `skyguard-web/pages.py` (`apple-touch-icon.png` + `fonts/*.ttf`).
- [x] **Web**: Exact `LightSky` / `DarkSky` palette sync with `Color.kt` (including teal/violet route endpoints `#0B6B63`/`#6B2FB3` and `#5FDCC4`/`#C3A6FF`).
- [x] **Web**: Sharp `0px` architectural geometry matching Android `RoundedCornerShape(0.dp)`.
- [x] **Web**: Highlighted center `Кошелёк` tab + renamed `Табло` → `Аэропорты`.
- [x] **APK**: Added **«Какой файл за что отвечает?»** cheat-sheet inside `SettingsHub` (`DataSection`), matching Web `#dataHub`.

## Stage 2 — Flight card & route map parity (PR #28)
- [x] **Web**: Full-bleed header banner (`cardBrandBar` for branded carriers, neutral `--tint` bar for others).
- [x] **Web**: Enlarged route map canvas (`660×240`) with crisp `Mulish` 700 teal/violet labels matching `FlightRoutePreview.kt`.
- [x] **Web**: Prominent `IATA` codes (`clamp(28px, 7vw, 38px)`) and `12px+` separated action sections.
- [ ] **Web**: Collapsible `<details>` accordions inside flight cards (`Погода`, `Воздушное судно`, `Наблюдения`, `Источники и изменения`, `История`).

## Stage 3 — Unified SettingsHub & API key probe parity (PR #28)
- [x] **Web**: Crisp `0px` `.settingsHubTabs` bar matching Android `SettingsHub.kt` (preserving all existing IDs).
- [x] **Web + APK**: Built-in **«Проверить ключ»** / **«Пробный поиск»** verified already present in both `sources.mjs` and `ApiSourceSettings.kt`.

## Stage 4 — Wallet deck & Web-only → APK backlog (PR #28 + #29 + #30)
- [x] **Web**: Sharp `0px` `WalletPassDeck`-style cards/spines + double-tap `qr → pdf417 → aztec` format toggle (without touching `.skyobs-wallet`).
- [x] **Web**: City-name search resolver (`resolvePortCode`), smart Yandex filter (hidden outside Board mode), collapsible card action accordions (PR #29 merged `0939b1d`).
- [x] **Telegram Mini App**: Native `ready()`, `expand()`, `BackButton` (closes open dialogs or returns to Flights), sticky SettingsHub tab bar, safe-area padding (`data-tg`).
- [ ] **APK**: Sync `SkyObs-Pro-build` (`com.skyguard.flight`) from `4.0.19` to `main`.
- [ ] **APK**: Verify explicit `Светлая / Тёмная` theme override persists cleanly across foldable display switches (Motorola Razr).
- [ ] **APK**: One-button unified **«Импортировать файл»** auto-detecting `.skyobs`, `.json`, `.skyobs-wallet`, `.skyobs-keys`, `.csv`.
- [ ] **iOS**: Capacitor wrapper around `skyguard-web` + GitHub Actions `macos-latest` TestFlight workflow.
