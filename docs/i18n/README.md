# Подготовка локализации SkyObs (Android & Web)

Текущие активные языки: **`ru`** (базовый) и **`en`**.

## Приоритетный план языков

| Язык | Android папка | Google Play код | Примечание |
| --- | --- | --- | --- |
| Хорватский | `app/src/main/res/values-hr/` | `hr` | Официально поддерживается Android и Play |
| Боснийский | `app/src/main/res/values-bs/` | `bs` | Официально поддерживается Android и Play |
| Сербский (кириллица) | `app/src/main/res/values-sr/` | `sr` | Основной код Play Console |
| Сербский (латиница) | `app/src/main/res/values-b+sr+Latn/` | — (внутри APK) | Рекомендуется для Сербии и **Черногории (`cnr`)**, т.к. отдельного `cnr` в Play Console нет |
| Немецкий | `app/src/main/res/values-de/` | `de` | DACH (DE/AT/CH) |
| Испанский | `app/src/main/res/values-es/` | `es` / `es-419` | Испания и Латинская Америка |

Дальнейшие кандидаты: `tr` (турецкий), `it` (итальянский), `fr` (французский), `pl` (польский), `pt-BR` (португальский), `ar` (арабский — потребуется проверка RTL).

## Как добавить новый язык

### Android
1. Скопировать файлы ресурсов из `app/src/main/res/values-en/` в `app/src/main/res/values-<code>/` (включая `strings_tickets_visa.xml`, `strings_ui.xml`, `strings_trip_itinerary.xml`).
2. Добавить `<locale android:name="<code>" />` в `app/src/main/res/xml/locale_config.xml`.
3. Постепенно заменить оставшиеся вызовы `tr("ru", "en")` на `stringResource(R.string.*)` в тех экранах, где нужна поддержка > 2 языков.

### Web (`skyguard-web/`)
1. Добавить код языка в `SUPPORTED_LANGS` в `skyguard-web/i18n.mjs` (сейчас вынесены `SUPPORTED_LANGS` и `PLANNED_LANGS`).
2. Добавить словарь переводов по ключам `WEB_DICT` и `EXTRA_EN`.
3. Прогнать `node --test skyguard-web/i18n.test.mjs`, `python skyguard-web/pages.py` и `python skyguard-web/verify-packages.py`.
