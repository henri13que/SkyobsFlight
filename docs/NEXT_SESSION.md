# SkyObs · статус и план следующей сессии

**Актуальное состояние (23.12.2026):**
- **Релиз Android:** **`4.0.7 (407)`** — автоархив завершённых талонов + удаление из архива, хронологический веер, единый расчёт **начала посадки** и **закрытия выхода** по официальным правилам 15+ групп авиакомпаний/хабов (`B2`, `W6/W9`, `FR/RK`, `U2`, `G9`, `JU`, `FZ`, `DP`, `U6`, `SIN`, `TK/EK/QR/EY/LH/SU/S7`), полная EN-локализация UI (**`RU=1169 EN=1169`**).
- **Свежий Web-пакет (`TEST 1.0.2`):** `build/skyobs-pages.zip` (`701 108` Б, SHA-256 `B1049174012BFD8796BBF5F8945A5493517BA905502654087971C21FC7A32B3F`, **`116/116 pass`**, `verify-packages.py` ОК).
- **Отчёты (в репозитории и на `3450100@gmail.com`):** [DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md) и [WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md).

---

## 1. Первые действия утром (P0)

- [ ] Загрузить **`build/skyobs-pages.zip`** на `skyobs.pages.dev` и проверить `/api/v1/health`.
- [ ] Одноразово настроить 24/7 опрос: добавить **`OAG_KEY`** в Cloudflare Pages + задеплоить `skyguard-web/cron-favt/` с **`HOOK_SECRET`**.
- [ ] Закоммитить и запушить локальную EN-локализацию (`RU=1168 EN=1168`) + отчёт `DEEP_AUDIT_2026-12-23.md`.
- [ ] Проверить `SkyObs-v4.0.6-arm64-debug.apk` на телефоне:
  - вкладка **`Кошелёк`** / **`Wallet`** и 6 категорий карточек (фильтры, редактирование, QR-скан из фото/PDF, `ACTION_DIAL`, бэкап `.skyobs`);
  - стопка с `spring`-анимацией, **`HorizontalPager`** с точками, двойной тап формата, **`≈HH:mm`**;
  - приоритет **`Файл (.pkpass / PDF)`** и авторазбор текста из PDF через ML Kit OCR;
  - английский интерфейс `Кошелёк`, `Рейсы`, `Аэропорты`.

---

## 2. Следующие задачи (из `DEEP_AUDIT_2026-12-23.md`)

1. Проверка SHA-256 трёх копий `visa-rules.json` в `verify-packages.py`.
2. Аудит `backup_rules.xml` / `data_extraction_rules.xml` (исключить API-ключи при `android:allowBackup="true"`).
3. Решение по `minSdk = 35` (Android 15+), release keystore и расширению R8.
4. Дочистка EN в системных/модельных слоях (`Notifications.kt`, `FlightModels.kt`, `JournalDialogs.kt`, `TimeZoneLabels.kt`, `OpenMeteoWeather.kt`).
5. Декомпозиция `SkyGuardRepository.kt` (`3 875` LOC) и `WalletTab.kt` (`2 301` LOC).
6. **Плановая ревизия виз (Google Calendar `3450100@gmail.com`):**
   - **`05.01.2027 10:00 MSK`** — проверка после истечения переходного периода 5-летних паспортов в `NL`/`SE`.
   - **`20.06.2027 10:00 MSK`** — полугодовая ревизия 88 правил РФ и 25 хабов Шенгена.

Подробный разбор всех 9 разделов, ограничений и рисков: [docs/DEEP_AUDIT_2026-12-23.md](DEEP_AUDIT_2026-12-23.md).  
Подробное сравнение «Кошелька» и проседаний Web: [docs/WALLET_COMPARISON_2026-12-23.md](WALLET_COMPARISON_2026-12-23.md).
