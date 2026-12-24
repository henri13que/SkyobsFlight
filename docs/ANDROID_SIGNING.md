# Подпись Android-сборок

`v4.0.10` и `v4.0.11` подписаны одним отладочным ключом с компьютера разработчика. Android ставит обновление поверх приложения, только если ключ тот же, поэтому GitHub Actions должен подписывать этим же ключом. Тогда переустановка не нужна, рейсы и ключи сохраняются.

SHA-256 сертификата (это публичные данные):

```
c3a025a0f3e251682a44f8f8f6a377040cabb0b83c2e348117cafa35fbc81c67
```

Сам файл ключа нельзя добавлять в репозиторий, отправлять в чат или по почте.

## 1. Проверить файл ключа

PowerShell на компьютере, где собирался `v4.0.11`:

```powershell
$ks = "$env:USERPROFILE\.android\debug.keystore"
& "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe" -list -v -keystore $ks -storepass android | Select-String "SHA256:"
```

Должно начинаться с `C3:A0:25:A0` и заканчиваться на `FB:C8:1C:67`. Если значение другое, секреты не добавлять: это не тот ключ.

## 2. Добавить секреты

GitHub → Settings → Secrets and variables → Actions → New repository secret.

| Секрет | Значение |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | файл ключа в base64, команда ниже копирует его в буфер обмена |
| `ANDROID_KEYSTORE_PASSWORD` | `android` (стандартный пароль отладочного ключа) |
| `ANDROID_KEY_ALIAS` | `androiddebugkey` |
| `ANDROID_KEY_PASSWORD` | `android` |

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes($ks)) | Set-Clipboard
```

Пароль стандартный и защиты не даёт, защищать нужно сам файл. Сохраните его копию офлайн: без него обновления поверх установленного приложения станут невозможны.

## 3. Проверить без публикации

Actions → Android Release (Obtainium) → Run workflow, тег равен `v` + `versionName`, `publish` выключен. Сборка проверит сертификат и приложит APK к запуску на 7 дней.

## 4. Выпустить

Отправить тег `v<versionName>` или запустить тот же workflow с включённым `publish`. Если сертификат APK не совпадает с указанным выше, релиз не публикуется.

## Локальные сборки

Без переменных `SKYOBS_KEYSTORE_FILE`, `SKYOBS_KEYSTORE_PASSWORD`, `SKYOBS_KEY_ALIAS`, `SKYOBS_KEY_PASSWORD` Gradle подписывает debug-сборку ключом этого компьютера, как раньше.
