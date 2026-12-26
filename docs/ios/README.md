# SkyObs for iOS — Migration & Launch Plan

This document captures the preparation plan for bringing **SkyObs Flight** to iPhone / App Store while keeping full compatibility with Android (`com.skyobs.flight`), Pro (`com.skyguard.flight`), and Web (`https://skyobs.fly`).

## 1. What We Already Reuse 100%
- **Web & API backend**: `https://skyobs.fly` (Cloudflare Pages + D1 + Worker).
- **Telegram notifications**: `@SkyObs_bot` (`/api/v1/client-bot`).
- **Privacy & Support**: `https://skyobs.fly/privacy`, `support@skyobs.fly`.
- **Portable data formats**:
  - `.skyobs` / `.json` (`schemaVersion = 6`) — flights, archive, boarding passes, baggage, airports.
  - `.skyobs-wallet` (`SkyWal01`, AES-256-GCM + PBKDF2 600k) — baggage, lounge cards, 6-category wallet.
  - `.skyobs-keys` — personal API keys (bring-your-own-key).
  - `.csv` — myFR24 / Flightradar24 flight history import.
  - `.pkpass` — Apple Wallet boarding passes (native on iOS!).

## 2. Two Realistic Paths

### Path A — Fast (PWA → Capacitor wrapper around `skyguard-web`)
- Works today on iPhone via **Add to Home Screen** (`skyobs.fly`).
- Wrap `skyguard-web` with Capacitor to publish to the App Store quickly with a single shared web codebase.
- Best for validating demand on iOS before investing in full native UI.

### Path B — Native (SwiftUI + ActivityKit + WidgetKit)
- Best native experience:
  - **Live Activities / Dynamic Island** (parity with Android 17 `ProgressStyle` notifications).
  - **WidgetKit** home screen & lock screen flight widgets.
  - **PassKit** native `.pkpass` boarding pass preview and Wallet integration.
  - **Keychain** secure storage for user API keys.
- Suggested screen structure (parity with Android):
  1. `Flights` (list + pinned active flight + route preview map).
  2. `Search` (AeroDataBox / OAG / VariFlight / Yandex Schedules).
  3. `Wallet` (boarding passes, IATA BCBP decoding, baggage, lounge cards).
  4. `Airports` (favorites, weather, boards).
  5. `Stats` (totals, monthly chart, airports, models, tail numbers, CSV import).
  6. `Settings` (Modules, API Keys, Data & Backups, Privacy/Licenses).

## 3. Requirements & Building Without a Mac
- **Apple Developer Program**: \$99/year.
- **CI Build**: GitHub Actions `macos-latest` runner can build, test, and sign `.ipa` packages and upload to TestFlight without needing a local Mac.
- **App Store Review Checklist**:
  - `PrivacyInfo.xcprivacy` (Required Reason API declarations for UserDefaults/file timestamps).
  - `NSCameraUsageDescription` (boarding pass QR/Aztec/PDF417 scanning).
  - `NSPhotoLibraryUsageDescription` (importing boarding pass screenshots/photos).
  - Reviewer note: *"All core features work without sign-in or API keys. Tap Show demo flight to test."*
  - Explicit disclaimer matching Google Play listing (unofficial data, not affiliated with airlines/governments).
