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
