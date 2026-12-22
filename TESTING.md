# Тестирование SkyObs

## Android 3.7.8 (365) и Web TEST 0.9.16

- **Android `3.7.8 (365)`** (`326/326` unit-тестов pass, `54` набора, `0` ошибок):
  - **Двухступенчатая ловля фактической посадки без перерасхода квот** (`FlightPolling.kt`, `FlightPollingTest.kt`):
    - адаптивный бесплатный опрос OpenSky / `adsb.lol`: **3 мин** (`> 1 ч` до ETA) → **90 с** (`15–60 мин`) → **45 с** (`≤ 15 мин` или после ETA);
    - `detectLandingTrigger`: при `onGround` или `≤ 300 м / ≤ 120 км/ч` в радиусе **25 км** от аэропорта прилёта (либо тишина `> 45 с` в **15 км** на `≤ 1000 м`) срабатывает **1** подтверждающий вызов к `OAG` / `AeroDataBox` (cooldown **180 с**);
    - мягкий fallback без ADS-B в окне `ETA − 5 мин … ETA + 20 мин` (`5 мин`).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.8-debug.apk` (`163 807 900` байт, SHA-256 `A667DDC020FF11030110836A58FDAD342F850703554D5F7B6621C631FCAC2F12`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.8-arm64-debug.apk` (`118 275 493` байт, SHA-256 `88F53D2D4891CC4940213D13A8902E737E91A2712375EF22997294A5B3C8FEB9`). Установлен на Motorola Razr 70 Ultra (`versionCode=365`, `versionName=3.7.8`, PID `28365`).
- **Web `TEST 0.9.16`** (`87/87` Node.js pass, `verify-packages.py` OK — `25` / `30` файлов):
  - **В `0.9.14`**: двухступенчатая ловля посадки (`live-extras.mjs`, `app.mjs`, `agent.mjs`) — адаптивный бесплатный опрос `adsb.lol` (`3 мин → 90 с → 45 с`), триггер касания (`180 с` cooldown) и мягкая янтарная плашка **«Борт на земле · ждём подтверждения прилёта»**. Новый тест в `live-extras.test.mjs`.
  - **В `0.9.15`**: векторный логотип **SkyObs** с белым **Ту-204** (`docs/brand/skyobs-logo-512.png`, `skyobs-logo-rounded-512.png`, `skyobs-logo-1024.png`, `skyobs-logo.svg` → `skyguard-web/icon.svg`) и обновлённое приветственное сообщение `/start` / `/help` бота с кратким списком возможностей.
  - **В `0.9.16`**: понятные тексты уведомлений Telegram (`agent-api.mjs`, `formatAlertText`) — без повторения номера рейса, без лишних ведущих нулей и без даты/часового пояса в одном дне; отдельные сообщения о взлёте (`🛫 TK414 вылетел в 14:02 · в пути ~4 ч 8 мин · прилёт около 18:10`), изменении расчётного прибытия (`Прилёт расч.: 18:00 → 18:10 (+10 мин)`) и фактической посадке (`🛬 TK414 прибыл в 18:07 · терм. B · багаж 24`) с дедупликацией дублей. Расширен тест в `agent.test.mjs`.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`449 166` байт, SHA-256 `FE1CAFBBCF1D30A42AF5BFE2E2175DC9FC88A4ADE3C8EDF6DD1F558FEA611FD0`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.16-local.zip` (`454 879` байт, SHA-256 `ACD6EE53B3BAA4AB896103DAAB3AB3D1F045800C06F5F1D88E6253C5BFEFFD51`).

### Android 3.7.7 (364) и Web TEST 0.9.13

- **Web `TEST 0.9.13`** (`86/86` Node.js pass, `verify-packages.py` OK — `25` / `30` файлов):
  - **Аккуратный значок `ⓘ` рядом с кодами аэропортов** (`agent.mjs`, `style.css`): `ⓘ` вынесен в отдельный `<span class="infoDot">` размером `16px` (`#78dcff`, выровнен по центру строки) вместо гигантского 52px символа.
  - **Группировка кнопок под карточкой рейса** (`app.mjs`, `style.css`): кнопки разнесены на 3 понятные группы с подписями: **«Отслеживание и обновление»** (`Отслеживание для клиента`, `Передать изменения`, `Обновить статус`, `Найти в небе`), **«Поделиться и инструменты»** (`Поделиться`, `Обновить погоду`, `В календарь`, `Для встречи`, `Борт / ICAO`, `Подписаться`) и **«Управление»** (`Изменить`, `Удалить` через разделитель).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`446 005` байт, SHA-256 `7E4B867BC099D8317667DADF396C5085F1DFACB6E7F30C3D4539E8BA76891FF6`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.13-local.zip` (`451 776` байт, SHA-256 `5FFDDB92723914D23841978C6F8B6030F7D9B57B6FEA1CDAF23701A1E2A50AE9`).

### Android 3.7.7 (364) и Web TEST 0.9.12

- **Web `TEST 0.9.12`** (`86/86` Node.js pass, `verify-packages.py` OK — `25` / `30` файлов):
  - **Длительность полёта и расстояние в шапке маршрута** (`agent.mjs`): в подзаголовке фирменной шапки рядом с датой добавлены `~ч мин` и `км` (`22 дек. · 4 ч · 1708 км · Turkish Airlines`).
  - **Кнопка «Передать изменения» и кликабельная ссылка** (`agent.mjs`, `app.mjs`, `style.css`): кнопка **«Передать изменения»** выведена всегда в `agentDialog` и на главную карточку Web/Telegram (при наличии активной ссылки); над кнопками «Копировать» / «Поделиться» / «Отозвать» показан сам URL (`.clientCopyLink`) для копирования в один клик.
  - **Бережная автопроверка статуса при открытии страницы** (`app.mjs`, `autoRefreshStatuses`): только для активных рейсов (`[вылет − 24ч, прилёт + 3ч]`), пауза **10 мин** (≤ 2 ч до вылета или в полёте) / **30 мин** (2–24 ч), максимум 3 рейса за открытие, остановка при `401`/`403`/`429`.
  - **Предпросмотр при импорте `.skyobs`** (`journal.mjs`): `confirm(...)` с числом найденных записей, разделением `прошлых` / `будущих планов` и дублей перед записью.
  - **Незашифрованный JSON-экспорт/импорт ключей для клиентов** (`index.html`, `sources.mjs`): в «Мои API» под спойлером «Выдать клиенту (JSON без пароля)» с явным предупреждением о безопасности (`confirm(...)` при экспорте).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`445 547` байт, SHA-256 `3AE33B9A3DEDB67686112D57F276EA7D67A3AA7006A72B0914BE0DA50E2005DA`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.12-local.zip` (`451 318` байт, SHA-256 `15E740FDEFAB2C8E50A5E8045B5392A3F6A4A8AFD32EC5693EBD62AB4492FB08`).

### Android 3.7.7 (364) и Web TEST 0.9.11

- **Web `TEST 0.9.11`** (`86/86` Node.js pass, `verify-packages.py` OK — `25` / `30` файлов):
  - **Поиск в небе прямо на карточке рейса** (`live-extras.mjs`, `app.mjs`, `agent.mjs`): кнопка **«Найти в небе»** (публичный `adsb.lol`: `hex` → `reg` → `callsign`, без ключа, с телеметрией высоты/скорости/курса прямо под миниатюрой и белым силуэтом Ту-204) + диалог **«Борт / ICAO»** (один ручной параметр `ICAO24` или позывной доверяется без двойной проверки, плюс регистрация и год выпуска / дата первого полёта).
  - **Возраст самолёта и фото** (`live-extras.mjs`, `agent.mjs`, `pages.py`): автоматическая подгрузка фото из Planespotters (`api.planespotters.net` добавлен в CSP `connect-src`), кураторский справочник бортов (`TC-JJZ`, `RA-89015`, `RA-73700`, `RA-73241`, `TC-LNC`, `TC-JOD`), поле `year` из `adsb.lol` и правильные русские склонения (`1 год / 2 года / 5 лет / 12 лет`).
  - **Кликабельная карточка аэропорта** (`VKO ⓘ` / `ⓘ IST`, `<dialog id="airportInfo">`): инфографика 2×3 (`IATA / ICAO`, страна, человеческий часовой пояс, местное время, координаты, регион), кнопка `Google Maps ↗` и прогноз Open-Meteo на 5 дней.
  - **Справка `index.html`**: актуализирован раздел «Telegram и ключи» (`localStorage`, `Telegram.SecureStorage`, `.skyobs-keys`, живой webhook `/api/v1/client-bot`).
  - Новые тесты: `live-extras.test.mjs` (`+5` проверок).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`443 796` байт, SHA-256 `ADF05801F15EF724FDD61DEFE09A518CAFF2A4C400AD7EDE6351F565A4192C82`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.11-local.zip` (`449 567` байт, SHA-256 `55F5BFA38F4E2345BAD610ADE56BBA30E1466370816F833F2C0D9C5C5DC569CF`).

### Android 3.7.7 (364) и Web TEST 0.9.10

- **Web `TEST 0.9.10`** (`81/81` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - **Единая карточка Web/Telegram и клиентской ссылки** (`agent.mjs`, `app.mjs`, `style.css`):
    - **после подтверждённого вылета** (`depActual` / `airborne` / статус `В полёте` и далее) скрываются `Терминал вылета`, `Стойки регистрации` и `Выход на посадку` — остаются только `Терминал прилёта` и `Багаж` (как в Android `3.7.7`);
    - **крупный отсчёт до прилёта `.etaBig`** (`24–32px Bold`, `tabular-nums` + `~... км до ...`) сразу под миниатюрой для всех рейсов в полёте;
    - **автопогода и история на главной странице Web/Telegram**: `app.mjs` всегда передаёт `clientRow(row)` в `showTracking`, запрашивает `weather_code` + ветер в `м/с` (кэш 15 мин), автоматически сохраняет локальную историю изменений (`status`, `gate`, `departureTerminal`, `arrivalTerminal`, `depEstimate`, `arrEstimate`) и прокидывает `age`, `signal`, `lat`, `lon`, `heading`, `airborne`, `photo` в `forClient`;
    - **компактные плашки погоды** (`compactWeather`): в спокойную погоду — чистый чип `🌤 +14°C` (полное описание в `title`), при осадках/тумане/дымке/сильном ветре — короткое условие;
    - **цветовая рамка статуса**: `.clientCard.warn` (янтарная при задержке ≥ 15 мин или смене гейта) и `.clientCard.alert` (красная при отмене/уходе на запасной).
  - Новые проверки в `agent.test.mjs` (скрытие стоек/гейта/терминала вылета, `.etaBig`, `compactWeather`).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`436 702` байт, SHA-256 `24EDAFB95C48A7DCD402326998F7878212D02F33C048ABAFFC46602A3F2A9509`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.10-local.zip` (`442 478` байт, SHA-256 `6373EF7F8E74424394E2BA8D2D5A3B2E67427B843A6D9B7C166D8BBD4AA091CE`).

### Android 3.7.7 (364) и Web TEST 0.9.9

- **Web `TEST 0.9.9`** (`81/81` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - **Блокировка прокрутки фона и аккуратная кнопка `×`** (`style.css`): `body:has(dialog[open]){overflow:hidden}` + `overscroll-behavior:contain` на `dialog`; в `#keys .keyTitle` выровнены заголовок и круглая кнопка `#cancelKeys` (`36×36px`, `inline-flex`, по центру), добавлен разделитель над `#keyBackup`.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`435 277` байт, SHA-256 `554C8259EA8885662D0E1A76BE6D35E0A6A8418D73F4024FE9D72CF75E0BE4B1`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.9-local.zip` (`441 054` байт, SHA-256 `C1850C97A1535A4EA582338DB628FFFD756ADC9F98845D10004A66141DA1A929`).

### Android 3.7.7 (364) и Web TEST 0.9.8

- **Web `TEST 0.9.8`** (`81/81` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - **Многоразовый зашифрованный перенос API-ключей `.skyobs-keys`** (`skyobs-backup.mjs`, `sources.mjs`, `index.html`): отдельный заголовок `SkyKey01`, `PBKDF2-SHA256` 600k + `AES-256-GCM` под паролем ≥ 12 символов (совместимость с кириллицей, полная изоляция от `.skyobs` журнала). Кнопки **«Выгрузить ключи»** и **«Загрузить из файла»** в диалоге «Мои API» автоматически применяют ключи в сессию, `localStorage` и `Telegram.SecureStorage`. Переносятся `OAG`, `AeroDataBox`, `Яндекс` (и в вебе — временный токен `OpenSky`); `openSkyClientSecret` и Android-only прокси/OAG-продукты не включаются. Новый тест в `v09.test.mjs`.
  - **Обновлённый силуэт Ту-204** (`routes.mjs`): двухпроходная отрисовка (тонкий внешний ореол `3.0` px + чистая белая заливка поверх), двигатели ПС-90А разнесены (`x = ±7.8`, просвет `4.4` px) — больше не прилипают к фюзеляжу.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`435 173` байт, SHA-256 `AB6E1AFEFF81B511395B19677B1945CEDD46F0BD72227EF2629B3FD4951D2DFE`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.8-local.zip` (`440 950` байт, SHA-256 `99D8F52E5768F1FA3A9ECAE2BFBC6A5A86822A4E6DA5B983FD740BE85D5396A3`).
- **Android `3.7.7 (364)`** (`325/325` unit-тестов pass, `54` набора, `0` ошибок):
  - **Экспорт API-ключей `.skyobs-keys`** (`ApiKeysBackup.kt`, `DashboardScreen.kt`): кнопка **«Выгрузить .skyobs-keys»** в Настройках → «Источники» (`SkyKey01`, `PBKDF2-SHA256` 600k + `AES-256-GCM`, пароль ≥ 12 символов, совместим с Web `TEST 0.9.8`). Выгружаются `OAG`, `AeroDataBox` и `Яндекс`; `openSkyClientSecret` и Android-only прокси/OAG-продукты не включаются. Новый тест `ApiKeysBackupTest.kt`.
  - **Кликабельная ссылка для клиента** (`ClientLinks.kt`): в диалоге «Доступ к рейсу» и в списке «Клиентские ссылки» над кнопками **«Поделиться» / «Отозвать»** выведен URL (`https://skyobs.pages.dev/track#…`); по нажатию копируется полная ссылка в буфер обмена (`«Ссылка скопирована»`).
  - **Обновлённый силуэт Ту-204** (`ic_map_plane.xml`, `FlightRoutePreview.kt`): двухпроходная отрисовка с разнесёнными двигателями ПС-90А (`x = ±7.8`, чистый просвет `4.4` px).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.7-debug.apk` (`163 807 900` байт, SHA-256 `CBB31518CDADEE7FFF9FEF811ADB612AAFFC270B49C0703CAFF93D11BBB442F4`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.7-arm64-debug.apk` (`118 275 493` байт, SHA-256 `B7790869518921668B921FB399B0326AE26739D0C7B35DF1AA7E6E6D48928BE6`). Установлен на Motorola Razr 70 Ultra (`versionCode=364`, `versionName=3.7.7`, PID `7467`).

### Android 3.7.6 (363) и Web TEST 0.9.7

- **Android `3.7.6 (363)`** (`324/324` unit-тестов pass, `53` набора, `0` ошибок):
  - **Белый векторный силуэт Ту-204** (`ic_map_plane.xml`, `FlightRoutePreview.kt`): заменил прежнюю иконку на карте (`osmdroid`) и глиф `✈︎` на миниатюре на узкофюзеляжный Ту-204 (вынесенные вперёд гондолы ПС-90А, стреловидное крыло с винглетами, узкий хвост, тёмная обводка, поворот по курсу).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.6-debug.apk` (`163 758 788` байт, SHA-256 `E4F07E43C912CF97C5B455E1E25ED02D9A0DAE9E43BEB725458BF957E9AE882E`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.6-arm64-debug.apk` (`118 226 381` байт, SHA-256 `C7C5110B30BD98069FDCC2ADB22DFE77008FD6C77DB992FDB65933CFFCAF74CA`). Установлен на Motorola Razr 70 Ultra (`versionCode=363`, `versionName=3.7.6`, PID `28597`).
- **Web `TEST 0.9.7`** (`80/80` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - **UI зашифрованной копии `.skyobs`** (`index.html`, `journal.mjs`): в разделе «Статистика» → «Данные» добавлены кнопки **«Экспорт .skyobs»** (пароль ≥ 12 символов с повтором) и **«Импорт .skyobs»** (с дедупликацией и поддержкой отмены `rollback`) поверх совместимого с Android `JournalBackup.kt` WebCrypto-модуля `skyobs-backup.mjs`.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`433 876` байт, SHA-256 `5276DFE7B796EDAF9DF7216C65B7E2BCA22BA8E37576BE2E001761EEDC0C660B`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.7-local.zip` (`439 652` байт, SHA-256 `AF5F63480E1BECF97A09F541C32DBFF6D9BE1E97FADA975244119792B0961D00`).

### Android 3.7.5 (362) и Web TEST 0.9.6

- **Web `TEST 0.9.6`** (`80/80` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - **Без лишней интерактивной карты** (`agent.mjs`): убрана раскрывающаяся вкладка «Интерактивная карта» (и очищен код `.osmDetails`/`openedMaps`).
  - **Отсчёт до прилёта и остаток км под миниатюрой** (`agent.mjs`, `style.css`): строка `.mapEta` перенесена сразу под миниатюру мелким шрифтом и дополняется расчётным расстоянием до аэропорта прилёта (`~... км до ...`) при наличии позиции; прогресс-бар `.mapProgress` расположен там же.
  - **Чистые времена без повторяющейся даты**: дата вылета (`22 дек.`) перенесена мелким дополнением внутрь цветной шапки под номером рейса; в `.clientRoute` отображается только время (`14:02`, `18:10`), а дата дописывается лишь если календарный день отличается от дня вылета (например, прилёт через полночь `01:15 · 11 Jan`).
  - **Белый векторный силуэт Ту-204 на миниатюре** (`routes.mjs`, `drawTu204`): вместо глифа `✈︎` рисуется узкофюзеляжный Ту-204 (вынесенные вперёд двигатели ПС-90А, стреловидное крыло с винглетами, узкий киль), с поворотом по курсу `heading` (`#ffffff` для свежего сигнала, `#ffbd58` для старого).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`433 199` байт, SHA-256 `A5460F0C93026C0FCDC2D787F1F1BE71546173C1771FC9286137B0D05683FC7A`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.6-local.zip` (`438 976` байт, SHA-256 `32BF2753BA20CA6D3B180D32D8B15E2961FD6D778A2637914CCBD4FEDBF7A653`).

### Android 3.7.5 (362) и Web TEST 0.9.5

- **Android `3.7.5 (362)`** (`324/324` unit-тестов pass, `53` набора, `0` ошибок):
  - **Быстрая передача изменений клиенту прямо с карточки рейса** (`ClientLinks.kt`): кнопка **«Передать изменения»** (`FilledTonalButton`) вынесена рядом с **«Отслеживание для клиента»** и отображается только при наличии активной клиентской ссылки для этого же участка. `ClientStreams.publish` возвращает `Boolean` (`true` — данные отправлены, `false` — без изменений), под кнопкой отображается результат («Данные переданы клиенту» / «У клиента уже актуальные данные» / текст ошибки).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.5-debug.apk` (`163 758 500` байт, SHA-256 `55BFDA534905240F37DD9FAD01BB2376931CD5ED5FF5F8E86186C7786DC4A45E`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.5-arm64-debug.apk` (`118 226 093` байт, SHA-256 `B7210667B4DD0E47AB2E1F170EA072F7A680ACBD5961346681B1FFA5F9E2B9C3`). Установлен на Motorola Razr 70 Ultra (`versionCode=362`, `versionName=3.7.5`, PID `20457`).

### Android 3.7.4 (361) и Web TEST 0.9.5

- **Android `3.7.4 (361)`** (`324/324` unit-тестов pass, `53` набора, `0` ошибок):
  - **Последняя позиция на карте всегда видна до прилёта/финального статуса** (`RouteProgress.kt`, `FlightRoutePreview.kt`): `SKY_LIVE_FRESHNESS_MS = 300_000L` (5 мин для живого маркера и ETA); старые точки (`> 5 мин` и `> 1 ч`) отображаются как последняя известная позиция с возрастом в часах и минутах (`1 ч 42 мин назад`).
  - **Частые обновления в воздухе**: `OPEN_SKY_INTERVAL = 180_000L` (3 мин в фоне, `FlightPolling.kt`) + автоопрос `onCheckAircraft()` каждые **60 с** внутри открытой карточки рейса (`FlightDetailsDialog`).
  - **Чистая карта без наложений** (`FlightMap.kt`, `FlightsTab.kt`): убрана плавающая плашка «Последний сигнал» поверх карты; статус вынесен в верхнюю строку рядом со звёздочкой (в одну линию с авиакомпанией и датой) в формулировке **«Местоположение получено X мин назад»** (`Green400` ≤ 5 мин, `Amber400` > 5 мин), над картой оставлена компактная подпись источника позиции.
  - Обновлены тесты под новый 5-минутный live / всегда видимый last-known и 3-минутный интервал опроса: `Release321Test`, `Release322Test`, `Release323Test`, `Release326Test`, `Release331Test`, `AirborneTest`, `FlightPollingTest`, `LivePositioningTest`.
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.4-debug.apk` (`163 742 116` байт, SHA-256 `5D6F094D3F8603A4BF32321B1A98CF5676C973136B59C89594F154933DA896D6`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.4-arm64-debug.apk` (`118 209 709` байт, SHA-256 `0C2B6B4E8102F1826D0BB11E57082E0A1DACA8247EFD47F1DDC63C7AC78CED3E`).
- **Web `TEST 0.9.5`** (`80/80` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - Из `0.9.4`: сигнал на клиентской карте сохраняется до прилёта (`!r.arrActual`), `stale = now - r.signal > 300000` (5 мин), возраст в часах и минутах (`1 ч 42 мин назад`).
  - В `0.9.5`: **попарное выравнивание клиентской карточки** (`agent.mjs`, `style.css`) — `.clientRoute` переведён на попарные строки общей сетки `1fr 1fr` (метка+часовой пояс, коды IATA, время, дельта/план/местное, названия аэропортов, плашки погоды, время погоды), чтобы строки не разъезжались при разном переносе текста; подпись карты обновлена на **«Местоположение получено»**.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`432 568` байт, SHA-256 `1D26038500B5D7AF1B1163493DC947D60B81922562D936E04A343D37140A5B0E`).
  - Локальный Node-пакет: `build/SkyObs-Web-0.9.5-local.zip` (`438 346` байт, SHA-256 `2AFD20BA94F40F6DD608336BAE94BCB25E2D1BF3345858C476ADD326C3825318`).

### Android 3.7.3 (360) и Web TEST 0.9.3

- **Android `3.7.3 (360)`** (`324/324` unit-тестов pass, `53` набора, `0` ошибок):
  - **1-часовое окно отображения позиции**: `SKY_DISPLAY_FRESHNESS_MS = 3_600_000L` в `RouteProgress.kt`, `3_600` с в `OpenSkyProxy.kt`, `3_600_000` мс в `preferredPosition()`. Обновлены 7 прежних тестов с лимитами 2/10/15 мин и добавлен `oneHourFreshnessAndSingleManualTrackerBypassDoubleCheck` в `LivePositioningTest.kt`.
  - **Доверие одному ручному параметру (`hasManualTracker`)**: если пользователь указал `ICAO24` **или** позывной, двойная проверка отключается и рейс отслеживается до прилёта/финального статуса (даже до фактического вылета). Для автообогащения двойная проверка (`HEX + позывной`) сохранена.
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.3-debug.apk` (`163 742 116` байт, SHA-256 `707A6E89C4B3A3596E13630C0ADC72E3556A36C93E103A426946B310AEB37498`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.3-arm64-debug.apk` (`118 209 709` байт, SHA-256 `BADD91FD3E694BB264A073FD4554B041CEBA6C0C6B30347D67D73A450ECC2517`).
- **Web `TEST 0.9.3`** (`80/80` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - Окно отображения сигнала на клиентской карте расширено до **1 часа** (`3600000` мс в `agent.mjs`).
  - **Постоянное хранение API-ключей** (`sources.mjs`, `index.html`, `style.css`): вместо небезопасных cookies используется клиентский `localStorage['skyobs_keys_v1']` + `Telegram.SecureStorage` (с чекбоксом «Запомнить на этом устройстве» и автозагрузкой при открытии сайта/Mini App). Кнопки «Забыть» и «Удалить с устройства» очищают ключи везде.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`432 281` байт, SHA-256 `AFEDD0AAB70FB396B9DDDC4BF86574EB9B9EBF290C7F277B281ACF927EF8D0CF`).

### Android 3.7.2 (359) и Web TEST 0.9.1

- **Android `3.7.2 (359)`** (`323/323` unit-тестов pass, `53` набора, `0` ошибок):
  - **Поиск конкретного борта (`SkyGuardRepository.kt`)**: исправлены баги в `lookupViaAdsbLol` / `locateAirborne` — при поиске по `HEX`/`reg` борт больше не отбрасывается из-за другого позывного или до вылета (показывается в `aircraftOnly` с картой, высотой, скоростью и текущим позывным), при смене борта `byRegistration`/`byCallsign` не отбрасываются из-за старого HEX, сетевые ошибки явно помечаются `network`. Живой `api.adsb.lol` подтверждён (`HTTP 200` на `v2/hex`, `v2/callsign`, `v2/reg`).
  - **Квоты только по позиционированию**: `RequestBudgetInterceptor.positioningSummary()` (только `OpenSky` и `adsb.lol` / `airplanes.live`); общие расходы по всем API остаются только в настройках.
  - **Кнопки карточки аэропорта (`AirportsTab.kt`)**: верхняя панель — `Онлайн-табло` (`FilledTonalButton`, `Schedule`) и компактная кнопка `Maps` (`OutlinedButton` с цветным значком `ic_google_maps_pin.xml`); убраны две громоздкие кнопки снизу; `OpenMeteoAttribution()` опущен в низ карточки погоды.
  - **Инфографика аэропорта**: сетка 2×3 плиток с иконками (`IATA/ICAO`, `Страна`, `ВПП`, `Высота`, `Координаты`, `Часовой пояс`) вместо построчного списка.
  - **Вход в аэропорт по 3-буквенному коду**: кликабельные `VKO ⓘ` / `ⓘ IST` прямо в строке кодов, без дубля кнопки `i` рядом с названием города.
  - **Человеческие часовые пояса**: `TimeZoneLabels.kt` (**Гринвич**, **Центральноевропейское**, **Восточноевропейское**, **Московское время**, **Тихоокеанское время**, **Гавайское время** и др.) в `FlightCard`, `AirportDetailsDialog` и `DaylightTimeline`.
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.2-debug.apk` (`163 742 116` байт, SHA-256 `8E7CCEB8A405AFBFF3CF2C3E2638AF5B42D734574916AAAC8C82244D6A7172B1`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.2-arm64-debug.apk` (`118 209 709` байт, SHA-256 `359C20963D5F5F8FC979074650C5B4508ADEB91861E9DEB96F8FBEFFEC53BC0B`).
- **Web `TEST 0.9.1`** (`79/79` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - `friendlyTimeZone()` в `routes.mjs`, подключено в клиентской карточке (`agent.mjs`) и основном вебе (`app.mjs`).
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`431 472` байт, SHA-256 `88FA75669082ECE9BF73ECD322784B11ECE67DE262B5E24C3528EE7513F2EE9F`).

### Android 3.7.0 (357) и Web TEST 0.9.0

- **Android `3.7.0 (357)`** (`322/322` unit-тестов pass, `53` набора, `0` ошибок):
  - **Контекстная карточка по фазе рейса**: в аэропорту (`<= 3 ч` до вылета / регистрация / посадка) — крупная 2-колоночная сетка `Терминал / Выход / Стойки` сразу под маршрутом; после прилёта — `Терминал прилёта / Багаж`; заранее — отсчёт сверху, сетка ниже.
  - **Компактные дедлайны**: `13:40 · расч.` вместо длинной ISO-даты `2026-12-22 13:40 · Расчётное время` для той же даты вылета (`PassengerFlightSection.kt`).
  - **Цветовой акцент статуса**: мягкая рамка `Amber400` при задержке ≥ 15 мин или смене гейта, `Red400` при отмене/уходе на запасной.
  - **Умная погода**: короткая подпись условия только при значимых осадках/тумане/грозе или порывах ветра ≥ 15 м/с; в спокойную погоду чистый чип глифа и температуры.
  - **MCT на автоматических пересадках**: `estimateConnectionMct` (`150` / `75` / `60` / `45` мин с явной пометкой «Оценка SkyObs · эвристика») и предупреждение `Ниже MCT` в `AutoTransferCard` и `automaticAlerts`.
  - **Фикс исчезновения логотипов в списке (`CarrierLogo.kt`)**: убран `alpha(0f)`, добавлен общий `tintableMarkCache` и фоновая предзагрузка прозрачности локальных PNG (`LaunchedEffect` на `Dispatchers.IO`) — `FJ910`, `DL5699`, `VS22` больше не пропадают при прокрутке `LazyColumn`, а `UA`/`AS` остаются скруглёнными цветными иконками.
  - Новые тесты: `ConnectionMctTest.kt` (включая `.skyobs` с кириллическим паролем `"ПарольДляSkyObs2026!"`).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.7.0-debug.apk` (`163 691 959` байт, SHA-256 `F9AC2A008D3AA73C142A2EF9C599BE30F2CD1D6929D995A1C1928122922BDBF9`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.7.0-arm64-debug.apk` (`118 159 552` байт, SHA-256 `FF51BE1FB65753B3985D62395275951BF041F97942760F3A9434EB70938E5150`).
- **Web `TEST 0.9.0`** (`78/78` Node.js pass, `verify-packages.py` OK — `24` / `29` файлов):
  - `catalog.py` → `catalog.json`: добавлены 16 тихоокеанских/американских хабов (`269` русских названий, включая `HNL`, `NAN`, `CXI`, `OGG`, `KOA`, `LIH`, `PPT`, `APW`, `TBU`, `GUM`, `ANC`, `PDX`, `SLC`, `AUS`, `BNA`, `RDU`).
  - `app.mjs`: сворачиваемый архив завершённых рейсов (`.archiveFold`), кнопка **«Импорт .ics»** (`ics.mjs`) и MCT-риск на карточках пересадок (`.autoLink.risky`).
  - `skyobs-backup.mjs`: совместимое с Android `JournalBackup.kt` WebCrypto-шифрование/расшифровка `.skyobs` (`SkyObs01`, PBKDF2-HMAC-SHA256 `600k`, AES-GCM-256, проверено с кириллическим паролем).
  - `v09.test.mjs`: проверки каталога, `estimateMct`, `.ics`, `.skyobs` и сквозного эталонного CSV `docs/myfr24-exchange.csv`.
  - Пакет Cloudflare Pages: `build/skyobs-pages.zip` (`429 938` байт, SHA-256 `A1D1CAFBFF8D9A69381608955F8B4652106B24C4ECF185781A6C66C8C1B801E8`).

### Android 3.6.5 (356) и Web TEST 0.8.13

- **Визуальная ревизия и типографика (без изменения наполнения)**:
  - **Android**: время вылета/прилёта (`24.sp Bold`, `tnum`) поднято сразу под кодами аэропортов (`36.sp`); погода увеличена с `11.sp` до **`15.sp SemiBold`** в тонированной плашке (`RoundedCornerShape(8.dp)`); убраны две `48.dp`-кнопки `Open-Meteo` между погодой и временем — вместо них одна компактная кликабельная строка `Open-Meteo · CC BY 4.0` в футере карточки (`10.sp`, `alpha 0.58`); `InfoTile` переведён в плитки (`22.sp Bold`, `tnum`, подпись uppercase) без дублирования полной строки `OAG Flight Info · Получено...`.
  - **Web / клиентская карточка `TEST 0.8.13`**: время (`22–29px Bold`, `tabular-nums`) сразу под кодами, погода в крупной плашке (`16px SemiBold` / `15px` в вебе), `.clientFacts` оформлены сеткой плиток (`23px Bold`), атрибуции (`Open-Meteo · CC BY 4.0 / METAR`, `Данные на ...`) убраны в приглушённый футер `.cardFooter`.
  - **Android `3.6.5 (356)`**: **`320/320` unit-тестов pass** (`52` набора, 0 ошибок).
    - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.6.5-debug.apk` (`163 675 575` байт, SHA-256 `F23162546BC045DD061C83A733675E26B1B4858D61E350C80E082175767F9C40`).
    - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.6.5-arm64-debug.apk` (`118 143 168` байт, SHA-256 `1D9FBD5F19A2FD5E8B181253B0E34C4623D681F9740339E90A4435561A85E9E0`).
  - **Web `TEST 0.8.13`**: **`73/73` Node.js pass**; `verify-packages.py` (`22` / `27` файлов); `build/skyobs-pages.zip` (`426 023` байт, SHA-256 `9E931D00119771268FEE3AB1F42E8D46A79EEC46F05D24CFE69E529CAEF4A427`).
- **Git**: коммиты `2b69ae5` и `fd74d95` запушены в `origin/main`.

### Android 3.6.4 (355) и Web TEST 0.8.12

- **Android 3.6.4 (355) — позиционирование в небе (по борту, позывному и вручную)**:
  - Подключён `adsb.lol/v2/callsign/{callsign}` (без ключа, ODbL 1.0, `SOURCE_ADSB_LOL`) как резерв к OpenSky и для рейсов, у которых ещё не назначен борт (`hex` → `reg` → `callsign` с учётом `operatingCarrierIata` и ручного позывного).
  - Добавлены поля `manualModeS` / `manualCallsign` на `TrackedFlight` (переживают автообновления API) и диалог **«ICAO24 / позывной»** прямо в карточке рейса с валидацией, подсказкой автопозывных и кнопкой **«Сбросить»**.
  - Кнопка **«Найти в небе»** доступна для активных рейсов даже без ключа OpenSky и без известного борта.
  - Обновлены `RouteProgress.kt` и `SkySample.kt` на `effectiveModeS`.
  - **`320/320` unit-тестов pass** (`52` набора, 0 ошибок, включая новые `LivePositioningTest.kt` и `CarrierLogoTest.kt`).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.6.4-debug.apk` (`163 675 575` байт, SHA-256 `4601EE07B670EEE30FDE735166DE07674FEE9EF05E0BAEA0C3F1F5E84919F56E`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.6.4-arm64-debug.apk` (`118 143 168` байт, SHA-256 `C2DFDC76E33870532D10A77EE2CCD09D5A6B4031993AD1B30B3C2E58B60AE030`).
- **Android 3.6.3 (354) — логотипы и русские названия в шапке карточек**:
  - `CarrierLogo.kt`: проверка прозрачности PNG (`shouldTintCarrierMark`) — из 927 локальных иконок 86 непрозрачных/залитых (`UA`, `AS`, `AZ`, `DY`, `CM`, `JU` и др.) больше не заливаются в белый квадрат, а выводятся в оригинальных цветах с `RoundedCornerShape(6.dp)` и тонкой рамкой; 817 прозрачных логотипов (`FJ`, `DL`, `VS` и др.) остаются контрастными силуэтами.
  - `AviationRegistry.kt` + `FlightPresentation.kt`: добавлены русские названия ~180 международных и тихоокеанских хабов (`HNL` Гонолулу, `NAN` Нади, `CXI` Киритимати, `SFO`, `LAX`, `EWR`/`JFK`, `DCA`/`IAD`, `LHR` и др.), `displayFlightNumber` (без лишних ведущих нулей) и `flightHeaderRoute` в `CompactFlight`, `FlightCard` и верхней панели карточки рейса.
  - **`315/315` unit-тестов pass** (`51` набор); ARM64 APK (`SkyObs-v3.6.3-arm64-debug.apk`, `118 094 016` байт, SHA-256 `6BB2EF172D5B21ED14288BFE1FE5541530BA8DC8AB28A43763AF3F98FABF440A`) проверен на Motorola (`PID 29089`).

### Android 3.6.2 (353) и Web TEST 0.8.12

- **Полировка и безопасность (пункт 2)**:
  - `StatusPill` получил параметр `onColor` (полупрозрачная контрастная плашка и текст в цвет заголовка на фирменных цветных шапках Android — решает слияние красной плашки «По расписанию» на красной шапке Turkish Airlines).
  - Кодшеринг: Android `clientFields` передаёт `operatingCarrier`, `agent-api.mjs` принимает поле, `agent.mjs` показывает `Факт. перевозчик: ...` / `Operated by ...` рядом с названием авиакомпании.
  - `gateway.mjs` читает `env.AGENT_HASH?.trim()` с резервным значением.
- **Статистика Web `stats.mjs` (пункт 3)**: клик по аэропорту на карте → список рейсов через него, переход из всех строк рейтинга и типов/конфигураций самолётов к рейсам и датам, сравнение до 2 лет (`compareYears`), раздельное отображение блок-времени («от стоянки до стоянки») и времени в воздухе с явными знаменателями (`timeBreakdown`).
- **Android 3.6.2 (353)**: **`308/308` unit-тестов pass** (`50` наборов, 0 ошибок).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.6.2-debug.apk` (`163 593 655` байт, SHA-256 `C37169E609C7143723C938F353CA05384D71FA25DC7A43598DC29AF98D446341`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.6.2-arm64-debug.apk` (`118 061 248` байт, SHA-256 `2B3AD188C585DD967D5234A5396DEEF31C2C9E4CB2983321FB2D6EC3AFBD17CA`). Установлен по Wi‑Fi на Motorola Razr 70 Ultra (`adb install -r` → `Success`, `MainActivity` `Status: ok`, `WaitTime: 514` мс, PID `17490`).
- **Web TEST 0.8.12**: **`73/73` Node.js pass** (включая новые тесты `compareYears`, `timeBreakdown`, `atlas`/`world` `hitPoints`, `operatingCarrier`). Пакеты `build/skyobs-pages.zip` (`425 739` байт, SHA-256 `396514831B74D5BF95F6DEA73E781686EB43350900675C2FB38C078E115375FF`) и `build/SkyObs-Web-0.8.12-local.zip` прошли `verify-packages.py` (`22` / `27` файлов). До выгрузки на `skyobs.pages.dev` работает `0.8.11`.

### Предыдущая проверка · Android 3.6.1 (352) и Web TEST 0.8.11

- **Живой сайт**: `https://skyobs.pages.dev/` → `/api/v1/health` вернул `{"version":"0.8.11","status":200,"protocol":"0.7.5","personal":true,"providers":["oag","rapid","yandex","sky","adsb"]}`.
- **Web TEST 0.8.11** (изменения поверх `0.8.5`–`0.8.10`):
  - 8 векторных эмблем из `app/src/debug/res/drawable/sg_logo_*.xml` перенесены в `catalog.json` (`marks`) для inline SVG без искажений и белого пятна (как в Android), убрана белая левая полоска, когда `accent == foreground`.
  - В цветной шапке: нормализованный номер рейса без ведущих нулей + маршрут на русском (`TK414 · Москва → Стамбул`), под ним авиакомпания; под крупными кодами аэропортов — названия аэропортов.
  - В `catalog.py` добавлены **165** крупных международных хабов (всего **253** русских названия городов и аэропортов, приоритет у `AviationRegistry.kt`).
  - Неизвестные поля (`Терминал вылета`, `Стойки регистрации`, `Выход на посадку`, `Терминал прилёта`, `Багаж`) всегда выводятся с `—`; при нулевом сдвиге от плана строки `Прогноз`/`По плану` не дублируются.
  - Пересадка на клиентской странице отображается в часах и минутах (`21 ч 20 мин` / `21h 20m`).
  - **Node.js**: **`71/71` pass**; пакеты `build/skyobs-pages.zip` (`424 177` байт, SHA-256 `7AFEFEBB19AC01A4E0BB1E144375C8BE527C1C12AD47C83E21F73316FBA46DD7`) и `build/SkyObs-Web-0.8.11-local.zip` прошли `verify-packages.py` (`22` / `27` файлов).
- **Android 3.6.1 (352)**: **`308/308` unit-тестов pass** (`50` наборов). ARM64 APK (`SkyObs-v3.6.1-arm64-debug.apk`, `118 061 248` байт, SHA-256 `E7DD4F742D6574974959CC316A7F9B9FD67C5F26171049C9625163AC02C3BA07`) установлен по Wi‑Fi на Motorola Razr 70 Ultra (`Status: ok`, PID `5572`). Универсальный APK остался от `3.6.0 (351)`.
- **Telegram**: webhook `/api/v1/client-bot` настроен и подтверждён вживую (`Уведомления о рейсе включены`), реализовано уведомление при отзыве подписанной ссылки.

### Предыдущая проверка · Android 3.6.1 (352) и Web TEST 0.8.5

- **Фирменные цветные шапки авиакомпаний (как в посадочных талонах)**: общая палитра из `CarrierPalette.kt` и `airline-brand-accents.txt` (`1 176` кодов в `catalog.json`), автоматический контраст текста (WCAG luminance `> 0.179`), акцентная полоска `5px`/`5.dp` слева, прозрачные логотипы без белой ячейки с монохромным окрашиванием для максимальной читаемости.
- **Telegram**: при отзыве подписанной ссылки (`op: 'revoke'`) только её подписчику уходит уведомление *«Ссылка на отслеживание рейса отозвана. Уведомления остановлены.»* (повторный отзыв, неподписанная ссылка и чужой `owner` ничего не отправляют).
- **Android 3.6.1 (352)**: `SkyObs-v3.6.1-arm64-debug.apk` (`118 061 248` байт, SHA-256 `E7DD4F742D6574974959CC316A7F9B9FD67C5F26171049C9625163AC02C3BA07`), установлено по Wi‑Fi на Motorola Razr 70 Ultra (`adb install -r` → `Success`, `MainActivity` `Status: ok`, `WaitTime: 561` мс, PID `5572`).
- **Web TEST 0.8.5**: **`70/70` Node.js pass** (включая новый тест `airlineBrand`), `build/skyobs-pages.zip` (`409 369` байт, SHA-256 `B0611482EC83957CFEA90FCF154659789FE97016FCB340B87AE380A7EC935627`). До выгрузки на `skyobs.pages.dev` работает `0.8.4`.

## Android 3.6.0 (351) и Web TEST 0.8.4

### Живая проверка Web 0.8.4 и Telegram

- **Опубликованный сайт**: `https://skyobs.pages.dev/` → `HTTP 200`, **`TEST 0.8.4`**.
- **Обработчик**: `/api/v1/health` → `{"version":"0.8.4","status":200,"protocol":"0.7.5","personal":true,"providers":["oag","rapid","yandex","sky","adsb"]}`.
- **Telegram webhook (подтверждено вживую)**: зарегистрирован на `https://skyobs.pages.dev/api/v1/client-bot`. Найдена и исправлена причина `500 Internal Server Error` в Cloudflare Workers: `fetch(..., { redirect: 'error' })` в `telegramSend` заменён на `redirect: 'manual'` с проверкой 3xx/`opaqueredirect`, добавлены ответ на `/start` и `/help`, авто-`trim()` секретов, безопасный разбор JSON и показ копируемой команды `/start <код>` без мгновенного ухода со страницы. После выгрузки `0.8.4` подписка в `@SkyGuardflightbot` сработала вживую (*«Уведомления о рейсе включены. Отключить все — /stop»*).
- **Исправления 0.8.1**: подписи аэропортов на `<canvas>` (`Вылет · ...` / `Прилёт · ...`) с резервной шириной, шрифтом с fallback и вставкой карточки в DOM до отрисовки; логотипы авиакомпаний с `object-fit: contain` и `flex`-выравниванием; не дублирующая карточку панель «Подробнее» (`.extraFacts` — в пути/расстояние, ICAO, пояс вылета, UTC, план, борт, погода, источник).
- **Node.js**: **`69/69` pass**. Пакет `build/skyobs-pages.zip` (`401 799` байт, SHA-256 `03885DD45C571802DF00E064A63235873EDA6ABF717F6CD2143E9A4A4FBF6B3B`).

### Android 3.6.0 (351) и Web TEST 0.8.0

### Сборка и установка

- **Android 3.6.0 (351)**: универсальная и ARM64 сборки прошли по **308 unit-тестов** (50 наборов, 0 ошибок и пропусков, включая 2 новых теста в `ClientLinksTest`).
  - ARM64 APK: `app/build/arm64/outputs/apk/debug/SkyObs-v3.6.0-arm64-debug.apk` (`118 044 864` байт, SHA-256 `42FEAE2B51E0D0AE9AD7DF304A445F11E418CA324BFBF7D8210A8B39EEC0E511`).
  - Универсальный APK: `app/build/outputs/apk/debug/SkyObs-v3.6.0-debug.apk` (`163 577 271` байт, SHA-256 `BF4E4D470D456C3E3DC95F7EABEA5B939C73319665872BC6C2B4664B130E4534`).
  - Нюанс сборки: при запуске универсальной сборки после ARM64 Gradle очищает `app/build/arm64/outputs/apk`, поэтому ARM64 следует собирать последним.
- **Motorola Razr 70 Ultra** (`adb-ZY22MQCJMJ-5ikTgO._adb-tls-connect._tcp`): обновлена по Wi‑Fi с `3.5.8 (350)` до `3.6.0 (351)` через `adb install -r` с сохранением данных. `MainActivity` запущена успешно (`Status: ok`, `WaitTime: 819` мс, PID `11251`).

### Web TEST 0.8.0

- **Node.js**: прошли **68/68** тестов (включая 7 новых тестов в `agent.test.mjs`: пустая D1 → `410`, история изменений, multi-leg маршрут, изоляция сообщений/контактов/открытий, фото Wikimedia Commons с лицензией, Telegram `subscribe`/`clientBot`, устойчивость `startViewer` при сбое сети). `node --check` прошёл на `app.mjs`, `agent.mjs`, `agent-api.mjs`, `routes.mjs`.
- **Пакеты** (`python pages.py` + `python verify-packages.py`):
  - `build/skyobs-pages.zip` (22 файла, `400 244` байт, SHA-256 `6FBFCAF710B96F13EC6B11ABFC75A13BAE0C56BFD1190D786C6048365AB9C119`).
  - `build/SkyObs-Web-0.8.0-local.zip` (27 файлов, `405 808` байт, SHA-256 `C6C51983C08D82B007F0272052380557F3445C7C72B5556AD476F836003DBF4B`).
- **Живой сайт**: на `https://skyobs.pages.dev/` подтверждено `TEST 0.8.0` (`HTTP 200`), `/api/v1/health` вернул `{"version":"0.8.0","status":200,"protocol":"0.7.5","personal":true,"providers":["oag","rapid","yandex","sky","adsb"]}`, обновлены `style.css` (`.osmBox`, `.gateNotice`, `.staleNotice`) и заголовок CSP (`thumb.wikimedia.org`, `upload.wikimedia.org`).
- **Остаётся проверить/настроить**: секреты Telegram (`BOT_TOKEN`, `HOOK_SECRET`, `BOT_USERNAME`) и webhook `/api/v1/client-bot`, а также ручная приёмка Safari / Telegram Mini App / внешнего дисплея Motorola.

## Android 3.5.8 (350) и Web TEST 0.7.9

### Установка

Универсальная сборка и ARM64 прошли по 306 тестов без ошибок и пропусков. Motorola Razr 70 Ultra обновлена с 3.5.7 (349) до 3.5.8 (350) с сохранением данных. MainActivity вернула Status ok. Процесс работал после копирования APK и четырёх файлов в Download/SkyObs/3.5.8. SHA-256 APK на телефоне совпал с локальным файлом.

### Импорт и пересадки

Учебный файл [myfr24-exchange.csv](docs/myfr24-exchange.csv) содержит 19 полей myFlightradar24 и SourceFrom, SourceTo, CsvMinutes. Для обмена установить SKYOBS_EXCHANGE_TEST=1 и запустить :app:testDebugUnitTest с Node в PATH. Тест JournalUpdateTest.exchangeFixture отправляет экспорт Kotlin в skyguard-web/exchange-check.mjs через stdin, читает обратный CSV и сравнивает все записи. Из пяти строк получаются четыре рейса с одним повтором. Проверяется нулевой прирост при повторном обогащении. Независимый тест дисковой ошибки имитирует отказ записи. Это не испытание заполненного накопителя устройства.

Автотесты охватывают кириллический пароль, неверный пароль, повреждение и обрыв файла, привязку с изменением часового пояса, пересадку из архива до вылета и исключение отмены. По исходному коду ApiSourceSettings проверки OpenSky и VariFlight привязаны к явным действиям. Сетевой замер на телефоне не выполнялся.

### Опубликованный сайт

61 тест Node прошёл. Обе упаковки проверены. В Chrome с skyobs.pages.dev открыта 0.7.9. Предпросмотр вставленного учебного CSV показал одну модель, одну регистрацию, неизвестный ZZZZ и одну ошибку даты. Предпросмотр отменён. Личный журнал не заменялся.

Проверка /api/v1/health вернула 0.7.9. В D1 у учебного рейса ZZ123 две ссылки. Дважды передана идентичная смена выхода на B12, оба ответа 200 с версией 2. Конфликтующая запись со старой версией получила 409. Обе ссылки сохранили B12. После отзыва первой ответы 410 и 200, после отзыва второй также 410. Платные API для проверки не использовались.

[Что проверить вручную](docs/CHECK_358.txt). Реальные Safari, Telegram, внешний экран и прерывание системного выбора файла требуют отдельной приёмки.


## Android 3.5.7 (349) и Web TEST 0.7.8

- Универсальная сборка и ARM64 прошли по 302 теста без ошибок и пропусков. На Motorola Razr 70 Ultra установлена 3.5.7 (349) через adb install -r. Запуск MainActivity успешен, процесс остался активным. APK и четыре документа скопированы в Download/SkyObs/3.5.7. SHA-256 файла совпадает с локальной сборкой.
- Web прошёл 60 тестов Node, включая смену даты между Парижем и Стамбулом, время аэропорта отправления и локальное прибытие. Проверены сборки Pages (22 файла) и локальная (27 файлов). В Chrome на skyobs.pages.dev после перезагрузки видна 0.7.8, /api/v1/health вернул 200 и ту же версию.
- Проверка работающей D1 через /api/v1/agent на учебном ZZ123. Создана одна карточка и два доступа. Обе страницы по протоколу чтения получили выход B12 вместо B8 и версию 2. Поле брони отсутствовало в ответах. Условное чтение вернуло same. После первого отзыва ответы 410 и 200, после второго отзыва последняя ссылка вернула 410. Авиационные API не вызывались.
- Проверка протокола не подтверждает весь путь от фоновой задачи телефона до экрана клиента. Остаётся [ручной сценарий](docs/CHECK_357.txt), включая Safari и Telegram. Личный журнал не заменялся.


[Главная](README.md) · [Архив проверок](docs/archive/TESTING.md)

## Android 3.5.6 (348) и Web TEST 0.7.7 · 21 декабря 2026

Android ARM64 прошёл lintDebug. Cloudflare принял 19 файлов. На [тестовом сайте](https://skyobs.pages.dev/) проверены метка TEST 0.7.7, открытие статистики, раздел привязок и масштаб карты 100% → 150% → 100%. [Обработчик](https://skyobs.pages.dev/api/v1/health) вернул статус 200 и версию 0.7.7 с протоколом 0.7.5. Платные запросы не выполнялись.

Прошли 302 JVM-теста и 56 тестов Node.js. На синтетической копии истории заполнено 416 строк, 413 моделей, 179 регистраций. Повторный прогон без обновлений. Отдельно проверены ручной выбор при несовпадении номера, переход суток и DST, снятие привязки, шифрование, отказ при неверном пароле и изменённом файле. Проверены экспорт и чтение CSV с многострочной заметкой, идентификаторами и привязкой. Обе веб-сборки проверены локально. ARM64 установлен на Motorola без очистки данных. Подтверждены версия 348, запуск и совпадение SHA-256 APK. Приёмка восстановления личного журнала и мобильного Telegram остаётся ручной. [Ручная приёмка](docs/CHECK_356.txt).

## Предыдущие версии · 21 декабря 2026

Android 3.5.5 (347) · 299 JVM-тестов прошли без пропусков. Собраны универсальный и ARM64 debug APK. ARM64 установлен поверх предыдущей версии на Motorola, запуск проверен.

Локальный тест CSV на 432 строки выделил 416 прошлых и 16 будущих перелётов. Для имитации старого журнала оставили основные поля прошлых рейсов. «Только обогатить» обновило 416 совпадений без добавления и удаления. Модель определена у 413 перелётов, регистрация заполнена у 179. Получены 24 семейства и 45 типов. Второй проход не внёс изменений. Журнал телефона в этом тесте не участвовал.

Web TEST 0.7.6 · прошли 54 теста Node.js и проверка пакетов. На skyobs.pages.dev проверены версия, статические файлы и интерфейс. Выбор CSV внутри нативного Telegram и отступы на физическом устройстве требуют ручной проверки. [Сценарий приёмки](docs/CHECK_355.txt).

## Android · приёмка статистики

1. На чистом профиле открыть «Итоги» → «Данные». Сводка должна быть пустой даже при наличии отслеживаемых рейсов.
2. Выбрать [контрольный CSV](docs/myfr24-example.csv). Проверить две новые строки, один повтор и одну ошибку. Отменить, открыть заново и подтвердить. Повторный импорт не должен добавлять строки.
3. Проверить годы 2024 и 2025. Для рейса без длительности не показывать придуманное время. Для отчёта в воздухе нужны обе отметки ВПП. Проверить карту и список аэропортов без сети.
4. Снять отметку, проверить сохранность обычного архива, перезапуск, отсутствие подписок и новых отслеживаемых рейсов. После удаления приложения отдельный журнал не восстановится автоматически.
5. Проверить реальную выгрузку myFlightradar24. До теста обезличить заметки и номера мест. Фактическая выгрузка проверяется локально без публикации.

6. Для файла с будущими датами отказаться от планов. Проверить неизменность отслеживания. Затем подтвердить часть строк, повторить добавление и отдельно заменить прошлое. Проверить сохранность ручных карточек.

## Архивная сборка · 3.3.4 (339)

Все 276 JVM-тестов прошли без пропусков. Обе сборки SkyObs проверены через apksigner verify v2. Сохранён идентификатор com.skyguard.flight. На телефоне проверить обновление с прежней версии, название под значком, подписи двух виджетов, сохранность поездок и талонов.

Веб-клиент прошёл четыре теста Node.js, включая исключение персональных полей и секретов из текста рейса. На https://skyobs.pages.dev/ в браузере проверены загрузка по HTTPS, метка TEST, пример ZZ101, предпросмотр сообщения с переходом через полночь и закрытие без отправки, прогресс рейса, удаление примера и открытие формы. Это гостевая страница, не проверка входа через Telegram. Реальный iPhone, запуск из Telegram и релизный сервер остаются отдельными проверками.

| APK | Байт | SHA-256 |
|---|---:|---|
| ARM64 | 117585408 | F542286B97B6B9F340CFCB191DE69A3DD238EC79BAB6463783DF30BDA8D5B6E0 |
| Универсальный | 163117815 | E86686CAC863E8403CA6A7EA15787A310B102CB1D30F2329143B598381AA52E1 |

## Как запустить

В PowerShell из корня проекта с установленным Android SDK и JDK Android Studio выполните следующие команды. Для автономного запуска добавьте --offline при наличии зависимостей в кэше Gradle.

~~~powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
.\gradlew.bat -PskyguardArm64=true :app:assembleDebug
.\gradlew.bat :app:lintDebug
~~~

[Отчёт тестов](app/build/reports/tests/testDebugUnitTest/index.html) формируется локально. Подпись и состав APK проверяйте отдельно через apksigner и APK Analyzer. Счётчик JVM-тестов не включает проверки интерфейса. Результат Lint для текущей сборки не зафиксирован.

## Приёмка на телефоне

Используйте учебные данные. Перед восстановлением копии сохраните текущее состояние и выберите тестовое устройство. Сценарии с внешними API могут расходовать квоту.

| Сценарий | Действие и ожидаемый результат |
|---|---|
| Обновление | Установить поверх предыдущего APK с той же подписью. Убедиться, что сохранены рейсы, талоны, напоминания и настройки |
| Табло | Открыть аэропорт в другой зоне. Проверить начало у текущей минуты, прокрутить вверх и добавить два рейса подряд. Список остаётся открытым, обе строки отмечены |
| Пересадки | Два соседних рейса с интервалом 23 ч 59 мин связаны. Ровно сутки исключены. Перенос времени, отмена, смена аэропорта и закрытие выхода меняют отображение |
| Карта | На тестовых ответах дать свежую позицию, старую, пустой список и несовпадение позывного. На карте нет двух противоречащих друг другу положений |
| Фото | Сверить регистрацию, автора и ссылку. Смоделировать 403, битую миниатюру и смену борта в процессе загрузки. Кнопка обновления фото не вызывает AeroDataBox |
| Прибытие | Проверить касание, постановку на стоянку и позднюю ленту. Отсчёт прекращается при посадке. Повторного уведомления о прибытии нет. Уточнение ленты не переносит срок архива |
| Семья | На учебных кодах переключить пассажира и формат, проверить возврат яркости и работу без сети. На тестовой MRZ проверить совпадение двух кадров и закрытие камеры при уходе в фон |
| Копия | Восстановить обезличенный архив старого формата. Рейсы и талоны сохраняются, прежние напоминания поездок не запускаются |
| Экраны | Проверить основной и внешний дисплеи Motorola, крупный шрифт, смену темы и возврат после блокировки |

Для отчёта достаточно названия сценария, версии, времени с часовым поясом, источника, кода ответа и наблюдаемого результата. Уберите из снимков паспортные данные, штрихкоды, бронирования, адреса с параметрами доступа и ключи.

## Предыдущая проверка источников Web TEST 0.7.5

20 и 21 декабря 2026 года проверены локальная страница, Cloudflare Preview и опубликованный сайт [skyobs.pages.dev](https://skyobs.pages.dev/). Время указано в UTC. Коды бортов относятся ко времени этих наблюдений.

На сайте и в /api/v1/health подтверждена версия 0.7.5. Сверены SHA-256 всех 15 статических файлов с архивом Pages. В ZIP также входят _worker.js, _routes.json и _headers. Проверка клиентом Node.js прошла, обычный запрос Python urllib к сайту получил HTTP 403. В браузере страница открылась. После обновления старой вкладки ключ нужно применить заново.

Для проверки пакетов выполните из skyguard-web команды node --test, python pages.py и python verify-packages.py. Последняя проверяет импорт модулей, собираемый обработчик, наличие обязательных файлов и запуск распакованного локального сервера без доступа к боевым подпискам.

| Сценарий | Проверка | Результат |
|---|---|---|
| Позиция ADSB.lol | Два разных HEX через браузер | BAW105 / 4078DE и THY6894 / 4BB21A. Локально в 21:14 и через Cloudflare в 21:16 получены обновившиеся точки. Это позывные, привязка к билету не выполнялась |
| Опубликованный сайт | 21 декабря в 02:00, ADSB.lol | AAL166 / A01112 и DAL468 / A04DFA дали свежие точки в браузере. При смене ADSB.lol на OpenSky сохраняется только введённый HEX |
| Локальный сервер | 21 декабря в 02:06, A01112 | OpenSky вернул AAL166 с временем 02:06:08, ADSB.lol вернул тот же позывной с временем 02:06:13. Оба HTTP 200 без ключа |
| OpenSky | Тот же HEX 4078DE | С компьютера HTTP 200 с BAW105 примерно за 1,2 с. В Cloudflare два тайм-аута HTTP 504. Разрешение чтения ответа для сторонней страницы отсутствовало |
| Погода | Запрос Open-Meteo для аэропортов учебной карточки JFK и IST | В браузере видны температура, ветер и время обоих аэропортов |
| Отказ поставщиков | Контрольное недействительное значение, без личных секретов | Поиск TK2 в OAG дал 401, AeroDataBox дал 403. Яндекс для LHR вернул 400 с указанием неверного ключа. Обработчик возвращает 401 и исходный код 400 без текста с ключом. На опубликованном сайте первый вызов LHR превысил время ожидания, ручные проверки LED и LHR дали ожидаемый отказ |
| Отсутствие полномочий | Запрос без ключа или со сторонней страницы | Три источника с ключом вернули 401 до обращения к поставщикам, чужой Origin получил 403. Ответы API имеют private, no-store |
| Успешный ответ с данными | Изолированный учебный ответ TK2 | Через браузер выбрали участок JFK → IST, сохранили, обновили, проверили гейт, терминал, регистрацию и расчётный прилёт. Учебные данные и ключ не входят в архив |
| Положительные ответы подписок | Модели форматов OAG, Яндекса и AeroDataBox | Автоматические тесты с подстановкой ответов прошли. Положительный запрос через публичный сайт с действующей личной подпиской пока не подтверждён |

### Приёмка с личными ключами

1. На [сайте](https://skyobs.pages.dev/) и по [адресу проверки](https://skyobs.pages.dev/api/v1/health) должна быть одна версия. Открыть «Мои API». При отсутствии источника включить его модуль в «Мой SkyObs».
2. После «Применить» ожидать подтверждение наличия в памяти и отдельное состояние доступа. При проверке первого запроса использовать действующий личный ключ, введённый только в поле приложения. Секреты из переписки заменить.
3. Для Яндекса сравнить вылеты LED или LHR и прилёты того же аэропорта. Пустая выдача отличается от отказа доступа. Проверить атрибуцию. Для AeroDataBox отдельно сверить номер и дату вылета при переходе через полночь UTC.
4. Сменить источник, убедиться в независимости настроек. После «Забыть в сеансе» и перезагрузки проверить отсутствие ключа и сохранность карточек. На iPhone и в Telegram отдельно испытать клавиатуру, хранилище и повторное открытие.
5. Перед проверкой уведомлений заменить раскрытый токен тестового бота, проверить права доступа и согласие на сообщения. В этой версии фоновые подписки на сайте выключены.
