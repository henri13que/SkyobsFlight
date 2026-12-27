# Инструкция для ИИ-агентов: процесс доработок, релизов и учёта отзывов SkyObs

Этот документ задаёт единый стандарт работы с репозиторием `henri13que/SkyobsFlight` для любых ИИ-агентов.

## 1. Структура рабочих папок (worktrees)
1. **Основной репозиторий (`main`)**: `C:\Users\gena\AndroidStudioProjects\SkyGuardFlight` — разработка, PR, CI, веб (`skyguard-web/`).
2. **Сборка Google Play (`com.skyobs.flight`)**: `C:\Users\gena\AndroidStudioProjects\SkyObs-Play` — выпуск `.aab` и папка `docs/play/releases/<version>/`.
3. **Сборка Pro (`com.skyguard.flight`)**: `C:\Users\gena\AndroidStudioProjects\SkyObs-Pro-build` — сборка `SkyObs-v<version>-debug.apk`.

## 2. Железные правила безопасности
- **Никогда не читать, не выводить и не коммитить** секреты: `upload-key.properties`, keystore-файлы, `AGENT_HASH`, `BOT_TOKEN`, `HOOK_SECRET`, API-ключи.
- Подпись `.aab` выполняется **только локально пользователем** через команду PowerShell с `upload-key.properties`.
- Проверяемый отпечаток загрузочного ключа Google Play:
  `SHA1: 7A:AB:34:4D:67:E4:F1:35:CD:1D:D5:ED:C5:00:F5:25:23:1A:92:83`

## 3. Порядок внесения изменений (PR + CI)
Ветка `main` защищена — прямой push запрещён.
1. Обновить `main` и создать тематическую ветку (`fix-...`, `feature-...`, `docs-...`).
2. Внести изменения, соблюдая проверки проекта:
   - **Android (`UiTextTest`)**: любой русский текст в новом коде — только в одном строковом литерале `tr("...", "...")` (без конкатенации `+` внутри `tr()`).
   - **Web (`i18n.test.mjs`)**: новые RU-строки дублировать на EN в `i18n-texts.mjs` и `STATIC_EN` (`i18n.mjs`).
   - **Web CSP**: не использовать inline `onclick="..."`, только делегированные обработчики (`data-...`).
   - **Сборка Pages (`verify-packages.py`)**: файлы только в корне `skyguard-web/`, бинарные ассеты перечислять в `binary_assets` в `pages.py`.
3. Локально прогнать проверку (например, `:app:testDebugUnitTest --tests "com.skyguard.flight.UiTextTest"` или веб-тесты).
4. Сделать commit, push и открыть PR (`gh pr create`).
5. Дождаться зелёных **всех 4 проверок CI**: `android`, `backend`, `proxy`, `web` (`gh pr checks <PR>`).
6. Слить PR командой `gh pr merge <PR> --squash --delete-branch`.

## 4. Обработка отзывов и ведение списка внедрений
При каждом баг-репорте или идее от пользователя (почта, Telegram, [GitHub Issues](https://github.com/henri13que/SkyobsFlight/issues)):
1. Разобрать причину и реализовать исправление через PR.
2. **Обязательно обновить** [`docs/community-changelog.md`](community-changelog.md):
   - Добавить строку в раздел **«Реализовано»** (или **«В работе / в очереди»**):
     `Дата | Что внедрено | Кто предложил / источник | Версия | Android | Web`
   - Помечать статус **Android** и **Web** отдельно — этот файл служит одновременно базой для анонсов и чек-листом подтягивания `skyobs.fly` (Web), Telegram Mini App и iOS.

## 5. Выпуск новой версии Play и Pro (+1)
1. Синхронизировать изменённые файлы из `SkyGuardFlight` в `SkyObs-Play` и `SkyObs-Pro-build`.
2. Поднять `versionCode` (+1) и `versionName` (+1) в `app/build.gradle.kts` **в обеих папках** (держать версии Pro и Play синхронными).
3. Создать папку `SkyObs-Play/docs/play/releases/<version>/` с файлами:
   - `release-notes.txt` (блоки `<ru-RU>` и `<en-US>`, кратко, до 500 символов на язык)
   - `checklist.md` (шаги подписи, проверки SHA1, загрузки и отправки на проверку)
4. Собрать **Pro APK** в `SkyObs-Pro-build`:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   Set-Location C:\Users\gena\AndroidStudioProjects\SkyObs-Pro-build; .\gradlew.bat :app:assembleDebug --no-daemon
   ```
5. Дать пользователю готовую команду для локальной сборки и подписи **Play AAB**:
   ```powershell
   Get-Content "C:\Users\gena\Documents\SkyObs-Play-key\upload-key.properties" | Where-Object { $_ -match '=' } | ForEach-Object { $k,$v = $_ -split '=',2; Set-Item "env:$($k.Trim())" $v.Trim() }
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   Set-Location C:\Users\gena\AndroidStudioProjects\SkyObs-Play; .\gradlew.bat :app:bundlePlay --no-daemon
   Copy-Item "app\build\outputs\bundle\play\app-play.aab" "docs\play\releases\<version>\SkyObs-play-<version>.aab" -Force; keytool -printcert -jarfile "docs\play\releases\<version>\SkyObs-play-<version>.aab" | Select-String "SHA1:"
   ```
6. **Важно про Google Play Console**: новые релизы загружать **в один основной трек** закрытого тестирования (где уже собраны все тестировщики), а не создавать новый трек под каждую версию.

## 6. Стиль общения с пользователем
- Отвечать кратко, на **русском языке**, с кликабельными `file://` ссылками (прямые слэши `/`).
- В PowerShell 5.1 не использовать `&&` / `||` — только `;`.
- Литеральный `$` в тексте экранировать как `\$`.
