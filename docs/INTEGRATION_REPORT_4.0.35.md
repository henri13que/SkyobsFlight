# SkyObs 4.0.35 (435) — Отчёт интеграции (`fix/visual-matrix` + `feat/ux-user-stories`)

Дата: 2026-12-29  
Интеграционная ветка: `integrate/4.0.35-ux-localization` (worktree `C:\Users\gena\AndroidStudioProjects\SkyObs-Integrate`)  
Целевая версия Android: `versionName = 4.0.35`, `versionCode = 435`

## 1. Объединённые ветки и резервные копии
- Общий предок (`merge-base`): `d7fd7cf`
- Ветка Codex: `fix/visual-matrix` (`34451fc`, резервная ветка `backup/codex-fix-visual-matrix-34451fc`, 27 коммитов после `d7fd7cf`, все 19 контрольных коммитов подтверждены в истории).
- Ветка Antigravity UX: `feat/ux-user-stories` (`2c27039`, резервная ветка `backup/ux-user-stories-2c27039`, 3 коммита: `b092951`, `93a3d1e`, `2c27039`).
- Merge-коммит: `e6fbaa0` (рабочие копии `SkyGuardFlight` и `SkyObs-UX` не изменялись).

## 2. Разрешённые конфликты (вручную, без потерь)
Из 20 пересекающихся файлов 18 объединились чисто; 2 текстовых конфликта разрешены вручную:
1. `skyguard-web/app.mjs` (строка 34) — объединены импорты из `./wallet.mjs`: сохранены `passengerLabel` (Codex) и `loadStoredTickets`, `matchTicketForFlight`, `focusWalletPass` (UX).
2. `skyguard-web/wallet.mjs` (строки 450–524) — сохранены оба блока: `passengerLabel`, `samePass`, `sameAttachment`, `expandableCode` (Codex) и `loadStoredTickets`, `normFlightCode`, `matchTicketForFlight` (UX).

## 3. Обнаруженные и исправленные пробелы при аудите после интеграции
1. Автоматический аудит `tr("ru", "en")` выявил 10 ключей из UX-волн 1–2 (`Ticket` в `tr-de.json`, `Booking`, `Until departure`, `Until boarding`, `Copy`, `Awaiting departure`, `Open`, `Clear search`, `Boarding`, `Copied`), отсутствовавших в словарях `app/src/main/resources/i18n/tr-*.json`. Все 10 ключей (+ `Copy PNR`) добавлены во все 8 словарей (`de`, `es`, `hr`, `bs`, `sr-Latn`, `sr`, `cnr-Latn`, `cnr-Cyrl`).
2. Проверена иекавица в `skyguard-web/bot-i18n.mjs` для `cnr-Cyrl`.
3. Подтверждена побайтовая идентичность `skyguard-web/normalize.mjs` и `backend/flight/normalize.mjs`.

## 4. Статус восьми направлений 4.0.35
| № | Направление | Статус в коде | Что проверено сейчас | Что осталось до релиза (после разрешения на сборки) |
|---|---|---|---|---|
| 1 | Локализация (10 языков) | Интегрировано | Web `223/223` + аудит всех 24 Android UX `tr()` и 6 Web UX `tr()` + 10-язычный тест TG `/start` | `:app:testDebugUnitTest` (включая `UiTextTest`), ручная проверка `sr`/`cnr-Cyrl` статистики |
| 2 | Визы и пересадки | Интегрировано | Web `visa` + `connection` тесты PASS (сохранены `1513b7a`, `6fe7999`) | `:app:testDebugUnitTest` + проверка возврата настроек на устройстве |
| 3 | Погода | Интегрировано | Web `223/223` (включая `6eeecf9` и `224883d`), погода прилёта в Android статус-баре | `:app:testDebugUnitTest`, офлайн и многодневный прогноз на устройстве |
| 4 | Качество воздуха (AQI / PM2.5) | Интегрировано | Маркеры `25d5ea4` подтверждены в `AirportsTab.kt` | Проверка на Android при шрифте 200% |
| 5 | Карты и схемы | Интегрировано | Маркеры `d62b5a7` и `4d0f367` подтверждены в `FlightMap.kt` и `routes.mjs` | Визуальная проверка коротких маршрутов и длинных городов |
| 6 | Общие ссылки `/track` и TG-бот | Интегрировано | Web `223/223`, 10 языков в `/track` и `/start`, возраст борта `< 10` лет | Проверка опубликованной тестовой ссылки после деплоя |
| 7 | Крупный шрифт и адаптивность | Интегрировано | Сохранены `53fd44c`, `589fee2`, `6eeecf9`; новые настройки уведомлений используют `ChoiceRow` и переносимые строки | Playwright `SKYOBS_LAYOUT_ONLY=1` и Android `VisualMatrixTest` (130–200%) |
| 8 | Визуальный и функциональный контроль | Подготовлено | Web `223/223` + `pages.py` + `verify-packages.py` OK (`64 68`) | `:app:testDebugUnitTest`, сборки Pro APK и подписанного Play AAB (`4.0.35 / 435`) |

## 5. Паритет Android Pro / Android Play / Web
| Возможность | Android Pro | Android Play | Web |
|---|---|---|---|
| 10 языков, визовый скоуп RU/EN, полное название МВП, погода, AQI/PM2.5, карты | Да | Да | Да (AQI/PM2.5 — Android) |
| Крупный шрифт (переносы кнопок/карточек/табло/вкладок, Clean & Soft) | Да | Да | Да |
| Привязанная бронь (PNR/билет/багаж), 1-тап Кошелёк ↔ Рейс, копирование, 5 поисков | Да | Да | Да |
| Города в заголовках поездок + защита задержки при `UNKNOWN` + возраст борта `< 10` лет | Да | Да | Да (возраст в TG-боте) |
| Live статус-бар T−3ч (комбо-иконки, место, стойки, погода прилёта) + настройки пушей/вибро | Да | Да | N/A (нет системного статус-бара Android) |
| Фирменный посадочный из карточки рейса + скрытие неизвестных полей | Да | Да | Да |
| Клиентские ссылки `/track` и TG-бот `/start` | Да | Исключено (политика Play) | Да |

## 6. Результаты тестов и собранные артефакты (выполнено на `1304553`)
- **Web unit-тесты (`node --test skyguard-web/*.test.mjs`)**: **223 / 223 PASS** (`0 fail, 0 skipped`).
- **Web упаковка (`pages.py` + `verify-packages.py`)**: **OK (`64 68`)** — `build/skyobs-pages.zip` и `build/SkyObs-Web-1.0.2-local.zip`.
- **Android unit-тесты (`.\gradlew.bat :app:testDebugUnitTest --no-daemon`)**: **466 / 466 PASS** (`0 failures, 0 errors, 0 skipped`, `BUILD SUCCESSFUL`).
- **Android Pro Debug APK (`4.0.35 / 435`)**:
  - Путь: `C:\Users\gena\AndroidStudioProjects\SkyObs-Integrate\app\build\outputs\apk\debug\SkyObs-v4.0.35-debug.apk`
  - `SHA-256`: `9050D07A3427B0D4344A34CCF1A3E50356083AE097FF681F53584BBDA09A3F5B`
- **Android Play Signed AAB (`4.0.35 / 435`, собран из чистых объединённых исходников `1304553` с `upload-key.properties` и R8)**:
  - Путь 1: `C:\Users\gena\AndroidStudioProjects\SkyObs-Play\app\build\outputs\bundle\play\app-play.aab`
  - Путь 2: `C:\Users\gena\AndroidStudioProjects\SkyObs-Play\docs\play\releases\4.0.35\SkyObs-play-4.0.35.aab`
  - `SHA-256`: `74981A621F2E1BEFB2BA4F496A3230674BB5B9592C9F1D47CE24A19E12584751`
  - Сертификат подписи `SHA1`: `7A:AB:34:4D:67:E4:F1:35:CD:1D:D5:ED:C5:00:F5:25:23:1A:92:83` (совпадает с `4.0.32`, `4.0.33`, `4.0.34`).

### Что осталось непроверенным
- Инструментальный прогон на эмуляторе / `VisualMatrixTest.kt` и полная Playwright-матрица (1120 комбинаций) на объединённом коде.
- Ручная проверка на реальном устройстве (Motorola) и публикация (не выполнялись до отдельного поручения).

## 7. План безопасного отката
- Все изменения изолированы в ветке `integrate/4.0.35-ux-localization`. `main` не тронут.
- Исходные состояния обеих веток сохранены в `backup/codex-fix-visual-matrix-34451fc` и `backup/ux-user-stories-2c27039`.
- Форматы `.skyobs`, `.skyobs-wallet`, `.skyobs-keys`, `visa-rules.json` и `SharedPreferences` полностью обратно совместимы (новые ключи настроек уведомлений имеют безопасные значения по умолчанию).
- Откат: `git revert -m 1 <merge-commit>` или возврат на резервную ветку.
