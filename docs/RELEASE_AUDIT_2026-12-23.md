# SkyObs Android — Release-аудит (23.12.2026)

## 1. `minSdk = 35` (Android 15+)
- **Факт из кода:** явные проверки `Build.VERSION.SDK_INT` есть только для `>= 36` (Promoted Live Updates / `ProgressStyle`) и `>= 37` (`MetricStyle` / `semanticStyle` / Local Network Permission).
- **Риски снижения до `33`/`34`:** потребуются проверки `edge-to-edge` отступов (в Android 15 оно принудительное), `CameraX` / `ML Kit`, `Glance` и поведение уведомлений/виджетов на Android 13–14 (на тестовом телефоне стоит Android 17).
- **Решение:** оставляем `minSdk = 35` осознанно как стратегию «Android 15+», пока нет запроса и тестовых устройств на Android 13–14.

## 2. Release Keystore и подпись
- В репозитории секреты подписи не хранятся. `.gitignore` расширен: игнорируются `*.jks`, `*.keystore`, `keystore.properties`, `*.p12`, `*.pfx`, `*.key`, `*.skyobs`, `*.skyobs-keys`.
- Рекомендация перед публичным релизом:
  1. Сгенерировать один постоянный `upload/release.jks` вне репозитория (и сделать офлайн-бэкап пароля + ключа).
  2. Подключать его через локальный `keystore.properties` (или env-переменные CI: `SKYOBS_KEYSTORE_PATH`, `SKYOBS_KEYSTORE_PASSWORD`, `SKYOBS_KEY_ALIAS`, `SKYOBS_KEY_PASSWORD`).
  3. Для GitHub Releases / Obtainium использовать одну и ту же подпись во всех выпусках, иначе Android не даст обновиться поверх установленного APK.

## 3. R8 и `app/proguard-rules.pro`
- Сейчас в `app/build.gradle.kts` для `release` включён безопасный `optimization { enable = true; packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**") }`.
- Добавлен файл [app/proguard-rules.pro](../app/proguard-rules.pro) с правилами для Gson (`@SerializedName`, `Signature`, `TypeAdapter`), `@Keep`, Retrofit-интерфейсов и `AndroidManifest`-точек входа (виджеты, `SkyGuardWorker`, `LiveRefreshReceiver`).
- **Важно:** перед расширением `packageScope` на `com.skyguard.flight.**` обязательно прогнать release-сборку с реальным импортом `.skyobs` / `.skyobs-keys`, бэкапом и сетевыми запросами всех провайдеров (так как часть DTO использует Gson-отражение без `@Keep`).

## 4. Переключение на домен `https://skyobs.fly/` (отложено до релиза)
- **Текущее состояние (23.12.2026):**
  - В Cloudflare Pages (`skyobs`) задан секрет **`AGENT_HASH`** (`Value encrypted`), выложен свежий `build/skyobs-pages.zip` (деплой `e4cf5c2e-b016-4423-9a13-3e086a492849`, `success`).
  - Оба домена (`https://skyobs.fly/` и `https://skyobs.pages.dev/`) работают параллельно на одной базе D1; любую ссылку `skyobs.pages.dev/track#TOKEN` уже можно открыть как `skyobs.fly/track#TOKEN`.
  - Telegram-бот (`@SkyGuardflightbot`) продолжает работать штатно, его webhook и подписки привязаны к этому же проекту Pages.
- **Чеклист при переходе на `https://skyobs.fly/` (с сохранением работы старых ссылок `skyobs.pages.dev`):**
  1. [ClientLinks.kt](../app/src/main/java/com/skyguard/flight/ClientLinks.kt#L62) — сменить `base = "https://skyobs.pages.dev"` → `"https://skyobs.fly"` (новые ссылки из Android).
  2. [agent-api.mjs](../skyguard-web/agent-api.mjs#L236) — сменить `PUBLIC_BASE = 'https://skyobs.pages.dev'` → `'https://skyobs.fly'` (inline-кнопки и ссылки Telegram-бота).
  3. [app.mjs](../skyguard-web/app.mjs#L2) — обновить `canPublish`, чтобы разрешать **оба** origin (`https://skyobs.fly` и `https://skyobs.pages.dev`).
  4. [sources.mjs](../skyguard-web/sources.mjs#L57) — учитывать оба хоста (`skyobs.fly` и `skyobs.pages.dev`) в проверке CORS-ограничений браузера.
  5. [api-client.mjs](../skyguard-web/api-client.mjs#L126) — обновить текст ошибки `origin`, упомянув `skyobs.fly`.
  6. [cron-favt/worker.js](../skyguard-web/cron-favt/worker.js#L6) и [.github/workflows/favt-ping.yml](../.github/workflows/favt-ping.yml) — при желании переключить `TARGET_BASE` / URL пинга Росавиации на `https://skyobs.fly`.
  7. Обновить соответствующие ожидания URL в тестах (`nav.test.mjs`, `stats.test.mjs`, `gateway.test.mjs`, `personal-integration.test.mjs`).
  8. Опционально добавить `www.skyobs.fly` с редиректом на `https://skyobs.fly/`.
