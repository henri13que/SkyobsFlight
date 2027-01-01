# SkyObs для iPhone · архитектурный план

> **Актуальный статус (01.01.2027):** первая рабочая версия **SkyObs `1.0.0 (6)` для iOS** уже реализована через **Capacitor 7 + нативный мост `ios-bridge.mjs` + облачный CI `macos-26` (без Mac)**, загружена в TestFlight (`SkyObs Public Beta`) и отправлена на Apple Beta App Review (подробнее в [IOS_BUILD_GUIDE.md](IOS_BUILD_GUIDE.md) и [Сравнение_платформ_SkyObs.md](Сравнение_платформ_SkyObs.md)).
> Ниже сохранён исходный архитектурный анализ перехода на Kotlin Multiplatform / Swift-расширения (WidgetKit, Live Activities, AVFoundation/Keychain) как справочник для будущих версий `iOS 1.1+`.

Записано 24.12.2026 по просьбе владельца. В основе плана присланные владельцем советы. Они сверены с кодом версии 4.0.17 и с официальной документацией, расхождения отмечены.

## Решение

**Kotlin Multiplatform + Compose Multiplatform.** Логика и экраны на Kotlin становятся общими для Android и iPhone. На Swift пишется только то, что Apple не даёт сделать иначе: виджеты и живые уведомления.

Отдельное приложение на SwiftUI выглядело бы роднее для iPhone, но это вторая кодовая база: все разборы ответов, правила и тесты пришлось бы писать и чинить дважды.

Compose Multiplatform для iOS считается стабильным [с версии 1.8.0](https://blog.jetbrains.com/kotlin/2025/05/compose-multiplatform-1-8-0-released-compose-multiplatform-for-ios-is-stable-and-production-ready/), май 2025.

## Сколько кода можно перенести

В советах указано 80–90 %. **Код это не подтверждает.** В приложении 149 файлов Kotlin, около 36 800 строк:

| Файлы | Строк | Доля | Что нужно |
|---|---:|---:|---|
| Без Android и Java | 3 961 | 11 % | Переносятся почти как есть, тексты экранов переводятся на общие ресурсы |
| Только библиотеки Java | 8 427 | 23 % | Заменить `java.time`, Gson, шифрование и другое |
| Обращаются к Android | 24 404 | 66 % | Разделить: логику в общий модуль, вызовы Android оставить отдельно |

Подсчёт сделан по файлам: если в файле хотя бы одно обращение к Android, он целиком попал в последнюю строку. После разделения общая доля вырастет, но до какой величины, станет видно только в ходе работы.

Самый большой файл, `SkyGuardRepository.kt` (3 938 строк), соединяет сеть, хранение и правила. Без его разделения общий модуль не собрать, а оно отложено до отдельной команды владельца ([список задач](NEXT_SESSION.md)).

## Чем заменить нынешние части

| Сейчас в Android | Для общего кода или iPhone |
|---|---|
| Retrofit, OkHttp | Ktor Client. Учёт лимитов запросов (`RequestBudgetInterceptor.kt`) переписывается под него |
| Gson | kotlinx.serialization. Старые сохранённые данные и резервные копии должны читаться, на это нужны тесты |
| `java.time` | kotlinx-datetime |
| jsoup (канал Росавиации, данные о самолётах) | Библиотека для разбора HTML с поддержкой iOS, подобрать |
| SharedPreferences | Multiplatform Settings или DataStore |
| Ключи в Android Keystore (`ApiSecretStorage.kt`) | Keychain |
| Камера: CameraX и ML Kit (талоны, документы) | AVFoundation и Vision |
| ZXing, рисование QR, PDF417 и Aztec | [qrose](https://github.com/alexzhirkevich/qrose), заявляет все три формата. Проверить настоящим сканером |
| Карта osmdroid | MapKit или другая карта с поддержкой iOS |
| Coil 2 (фото самолётов) | Coil 3 |
| WorkManager, проверка каждые 15 минут | BGTaskScheduler. iOS сама решает, когда запускать проверку, точных интервалов нет |
| Виджеты Glance (3 вида) | WidgetKit на Swift |
| Живое уведомление о рейсе | Live Activities на Swift |
| Импорт из календаря телефона | EventKit |
| 1 284 строки текста на русском и на английском | Общие ресурсы Compose. В советах число 1 255, оно устарело |

Главное отличие для пользователя: **слежение в фоне на iPhone будет реже и менее предсказуемо.** Надёжные уведомления при закрытом приложении требуют сервера и push, то есть платного аккаунта Apple. Бот в Telegram этого ограничения не имеет.

## Этапы

1. **Подготовка.** Поднять Kotlin: сейчас 2.2.10, для iOS [рекомендуется 2.2.20 или новее](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html). Создать модуль `shared`. С нынешним AGP 9 он подключается [плагином `com.android.kotlin.multiplatform.library`](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html), а `app` остаётся отдельным модулем. Плагин не поддерживает варианты сборки, поэтому отличия версии для Google Play остаются в `app`.
2. **Логика.** Перенести модели, разбор ответов (`WeatherParsers.kt` и другие) и правила вместе с их тестами. После каждого шага Android собирается и проходит все проверки.
3. **Сеть и хранение.** Ktor, общий формат данных, Keychain. Ключи, как и в Android, у каждого пользователя свои.
4. **Экраны.** Рейсы, поиск, «Кошелёк», аэропорты, статистика.
5. **Оболочка `iosApp/`.** Небольшой проект Xcode, который открывает общие экраны.
6. **Части на Swift.** Виджеты, Live Activities, камера.
7. **Сборка `.ipa` в GitHub Actions** и проверка на настоящем iPhone.

Нынешняя версия Android не должна ломаться ни на одном этапе. В советах названа 4.0.11, сейчас уже 4.0.17.

## Сборка без своего Mac

**Репозиторий публичный**, поэтому обычные машины GitHub для него [бесплатны](https://docs.github.com/en/billing/concepts/product-billing/github-actions). Для закрытого репозитория минута macOS стоит [примерно в 10 раз дороже Linux](https://docs.github.com/en/billing/reference/actions-runner-pricing).

Ниже **пример, он ни разу не запускался**: папки `iosApp` ещё нет. В `.github/workflows` он не добавлен. От присланного варианта отличается запуском только вручную (метки `v*` в проекте уже означают релиз Android) и Java 21, как в остальных проверках.

```yaml
name: iOS IPA (unsigned)

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build-ios:
    runs-on: macos-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'
      - name: Archive without signing
        run: |
          xcodebuild -project iosApp/iosApp.xcodeproj \
            -scheme iosApp -configuration Release \
            -sdk iphoneos -destination 'generic/platform=iOS' \
            -archivePath build/SkyObs.xcarchive \
            CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
            archive
      - name: Package the .ipa
        run: |
          mkdir -p build/Payload
          cp -R build/SkyObs.xcarchive/Products/Applications/*.app build/Payload/
          cd build
          zip -qr SkyObs-unsigned.ipa Payload
      - uses: actions/upload-artifact@v4
        with:
          name: SkyObs-iOS-IPA
          path: build/SkyObs-unsigned.ipa
```

## Установка на iPhone бесплатно

- **С Mac:** через Xcode с обычным Apple ID (Personal Team). На iPhone включить «Режим разработчика» и подтвердить доверие в «Настройки → Основные → VPN и управление устройством».
- **С Windows:** файл `.ipa` ставят программы Sideloadly или AltStore. Они сторонние, не от Apple, и просят войти в Apple ID. С SkyObs не проверялись.

[Ограничения Apple](https://developer.apple.com/help/account/basics/about-your-developer-account) для бесплатного аккаунта:

- приложение работает **7 дней**, потом его нужно собрать или подписать и поставить заново;
- не больше 3 таких приложений на устройстве, 3 устройств и 10 App ID;
- **только свои устройства**: передать приложение клиентам или тестерам нельзя;
- **нет push-уведомлений**, iCloud, Apple Pay и входа через Apple ([список](https://expo.dev/blog/apple-developer-program-explained-free-vs-paid)). Местные уведомления, которые создаёт само приложение, работают.

Для TestFlight и App Store нужен платный Apple Developer Program, 99 $ в год.

## Что решить перед началом

- Есть ли iPhone для проверки: без него нельзя проверить камеру, фон и виджеты.
- Нужен ли платный аккаунт Apple. Для личной проверки хватит бесплатного, для клиентов нет.
- Условия источников данных для версии в App Store.
