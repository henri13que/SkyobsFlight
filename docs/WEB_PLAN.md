# SkyObs Web и Telegram · `TEST 1.0.2`

**Веб-пакет:** `TEST 1.0.2`. Состояние, проверки и задачи: [NEXT_SESSION.md](NEXT_SESSION.md).

[README](../README.md) · [Android](ANDROID_PLAN.md) · [План и проверки](NEXT_SESSION.md) · [Настройка Telegram](../TELEGRAM_MINI_APP.md) · [Запуск локально](../skyguard-web/README.md)

[Сайт](https://skyobs.pages.dev/) · [Health check](https://skyobs.pages.dev/api/v1/health)

---

## 1. Ключевые разделы Web (`skyguard-web/`)

- **Рейсы:** отслеживание по номеру/маршруту, импорт `.ics` и CSV, автоматические пересадки с MCT-риском, дедлайны `BeforeBoarding`, баннер Росавиации для вылетов из РФ до взлёта.
- **Поиск и табло аэропорта:** переключение `По номеру` / `По маршруту` / **`Табло`** (одно поле аэропорта + быстрые кнопки `SVO/LED/AER/DME/VKO/KZN`, `Вылеты / Прилёты`, `Вчера / Сегодня / Завтра`, живой фильтр, поддержка Яндекса и OAG). Мгновенный переход из карточки аэропорта сразу на загрузку табло.
- **Кошелёк (`wallet.mjs`, `pass-enrich.mjs`):**
  - Приоритет полного файла (`.pkpass` / PDF) с подсказкой; сырые фото и PDF не сохраняются и не открываются — строится карточка с чистым кодом QR, PDF417 или Aztec (`pass-code.mjs`).
  - Парсинг расширенных полей `.pkpass` (группа/зона, багаж, ручная кладь, `fareClass`, `membershipStatus`, `priorityStatus`, `securityScreening`, `arrivalTerminal`/`arrivalGate`, `backFields`, мультисегменты M2/M3, цвета и логотип).
  - Текстовый разбор PDF (`FlateDecode` через `DecompressionStream`), автоопределение `e-ticket`, кода валидатора, `self-transfer`.
  - Человекочитаемый багаж, расшифровка `docCheckStatus`, подсказка по месту с учётом типа борта, **`≈HH:mm`** в плитке «Посадка» при живом рейсе.
  - **6 категорий тревел-кошелька** (`skyobs.travelWallet.v1`): Лояльность, Транспорт, Страховка (`tel:` кнопка ассистанса), Отель и авто, e-Visa / ETA (без номера паспорта), eSIM / карты + генерация QR.
- **Аэропорты (`airport-card.mjs`):** карта Esri/OSM с переключателем слоёв, световой день, погода Open-Meteo и 5-дневный прогноз.
- **Итоги:** импорт `myFlightradar24` (CSV), WebCrypto-резервная копия `.skyobs` (совместима с Android), годовая сводка, сравнение 2 лет, атлас маршрутов.
- **Визы (модуль `'visa'`, ВЫКЛ по умолчанию):** `88` проверенных правил РФ + `25` шенгенских хабов (`visa-rules.json`), сверка MRZ на талоне (без сохранения данных документа).

---

## 2. Автономный OAG-опрос и Telegram-уведомления

В `agent-api.mjs`, `gateway.mjs` и `cron-favt/worker.js` реализована автономная рассылка без ручного нажатия:
- **3-часовое окно TG:** уведомления по ключевым полям (`gate`, `departureTerminal`, `checkIn`, `depEstimate`, `status`, `depActual`) уходят строго в **`[T−3 ч … фактический вылет]`**. Шум в круизе подавляется.
- **Прилёт:** уведомление об `arrActual` отправляется **ровно 1 раз**, после чего опрос прекращается.
- **Росавиация:** пуш уходит строго для вылетов из РФ внутри окна **`[T−3 ч … взлёт]`**; длительное закрытие, начавшееся раньше, не помечается отправленным до `T−3 ч` и срабатывает сразу при открытии окна.
- **`POST /api/v1/auto-poll`** (защищён `X-SkyObs-Cron-Secret === env.HOOK_SECRET`): опрашивает только **OAG** (`env.OAG_KEY`) и только активные потоки с ≥ 1 подписчиком TG.
  - Интервалы: `15 мин` (`T−3 ч…T−1 ч`), `7 мин` (`T−1 ч…взлёт`), `0` в круизе, `5 мин` (`ETA−15 мин…ETA+4 ч`).
  - Квоты D1: `AUTO_POLL_MAX_PER_TICK=5`, `AUTO_POLL_DAILY_CAP=120`, backoff `15 мин` при ошибке.
- **Мультисегментные ссылки:** доступ ко 2–4 участкам сохраняется даже после завершения/архивации первого рейса.

### Одноразовая настройка 24/7 в Cloudflare
Для уведомлений Росавиации достаточно развернуть Worker без секретов: [cron-favt/README.md](../skyguard-web/cron-favt/README.md). Шаги ниже нужны для опроса OAG.

1. Загрузить свежий `build/skyobs-pages.zip` в Cloudflare Pages (`skyobs`).
2. Добавить секрет **`OAG_KEY`** в Pages → Settings → Variables and Secrets (опционально `AUTO_POLL_DAILY_CAP`, по умолчанию `120`).
3. В `skyguard-web/cron-favt/`:
   ```powershell
   npx wrangler secret put HOOK_SECRET   # то же значение, что в Pages
   npx wrangler deploy
   ```

---

## 3. Источники данных и границы безопасности

| Задача | Источник | Примечание |
|---|---|---|
| Статусы, табло, авто-опрос | OAG Flight Info / AeroDataBox | Личные ключи; проксируются через same-origin `/api/v1/*` |
| Табло и расписания | Яндекс Расписания | Личный ключ; только заголовок `Authorization` |
| Позиция борта | ADSB.lol → `opendata.adsb.fi` | Без ключа; `rr_lat`/`rr_lon` помечается как `район приёмника (без GPS)` |
| Ограничения РФ | Росавиация (`@favt_info`) | `GET /api/v1/favt`, краткий статус вылета и прилёта в РФ |
| Погода и прогноз | Open-Meteo | Без ключа, кэш 15 мин |

Ключи не пишутся в URL, логи, базу или ответы. Смена ключа сбрасывает сеансовый кэш этого поставщика.

---

## 4. Проверки и сборка пакетов

```powershell
Set-Location skyguard-web
node --test                      # 116/116 pass
Set-Location ..
python skyguard-web\verify-packages.py   # Pages and portable Node distribution OK. 37 42
```
