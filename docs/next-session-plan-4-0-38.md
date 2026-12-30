# План следующей сессии — SkyObs 4.0.38 → 4.0.39

Актуальная ветка: `feat/4.0.38` в `C:\Users\gena\AndroidStudioProjects\SkyObs-Integrate`.
Репозиторий `C:\Users\gena\AndroidStudioProjects\SkyGuardFlight` не модифицируется (кроме копирования собранного `build\skyobs-pages.zip`).

---

## 0. P0-баг из живой проверки 4.0.38 на устройстве (починить ПЕРВЫМ делом в `4.0.39`, Android + Web)
По скриншотам `QF408` (Qantas) и `VS22` (Virgin Atlantic):
1. **Заливка многоцветных логотипов-хвостов в сплошной силуэт** (`CarrierLogo.kt` `shouldTintCarrierMark` ↔ `skyguard-web/agent.mjs` `isTintableImg`):
   - **Причина**: сейчас `shouldTintCarrierMark` / `isTintableImg` проверяют только прозрачность углов и долю непрозрачных пикселей (`<= 85%`). У хвостов `QF.png` (белый кенгуру на красном треугольнике), `VS.png` (белая надпись Virgin на малиновом хвосте) и других многоцветных эмблем углы прозрачные, а площадь хвоста ~40% → срабатывает `ColorFilter.tint(onBrand)` / `brightness(0) invert(1)`, который закрашивает ВСЮ внутреннюю графику в сплошной чёрный/белый силуэт!
   - **Фикс (Android + Web)**:
     - В `shouldTintCarrierMark` (Android) и `isTintableImg` (Web) проверять цветовое разнообразие непрозрачных пикселей: если в логотипе присутствуют контрастные цвета (например, светлый/белый рисунок поверх цветного тела — высокая дисперсия яркости или `>= 2` выраженных цветовых кластера), возвращать `tintable = false` (не заливать в монохромный силуэт!).
     - В `AirlineLiveryRegistry.kt` / `liveries-205.mjs` провести аудит `knockoutLogo` у всех многоцветных эмблем (`VS`, `QF` и др. из 205 авиакомпаний): если эмблема многоцветная/двухцветная — ставить `knockout = false`, а при совпадении цвета эмблемы с цветом шапки — показывать на аккуратной белой/полупрозрачной плашке (или в оригинале с мягким ореолом).
2. **Чёрный текст на красной шапке рейса (`QF408` Qantas, `#EB1725`)**:
   - **Причина**: на ярко-красной шапке (`luminance ≈ 0.19`) формула выбора цвета текста `onBrand` выбирает чёрный текст (`4.7:1` vs `4.4:1`), хотя визуально на красном градиенте (`#EB1725 → #6B000D`) белый текст значительно читаемее (а у `QF` в `AirlineLiveryRegistry` стоит `light = false`, т.е. шапка тёмная!).
   - **Фикс (Android + Web)**: уважать флаг `light = false` из `AirlineLiveryRegistry` / `CarrierPalette` (при `light = false` и тёмно-красном/малиновом градиенте всегда использовать белый `onBrand` `#FFFFFF`, слегка затемнив стартовый стоп красного `#EB1725 → #D41322` чтобы WCAG-контраст белого был строго `>= 4.5:1`!).

---

## 1. Сборка и живая проверка релиза `4.0.38` (выполнено 30.12.2026; остаток на проверку вживую)
1. **Версия `4.0.38`**: поднять `versionCode` / `versionName` в `app/build.gradle.kts` (`438` / `"4.0.38"`), обновить `ios-capacitor/package.json` и `skyguard-web/pages.py` (если требуется).
2. **Android Pro APK** → залить на Motorola Razr 70 Ultra по Wi-Fi ADB и проверить вживую:
   - Раскрытая стопка посадочных при масштабе шрифта `130%` и `200%`: плавность раскрытия/сворачивания, наклон на ходу, перенос длинных подписей, нажатие по нижнему талону, вытягивание талона вбок.
   - Автообрезка логотипов (`JU`, `AF`, `OS`, `SU`) в шапке и стопке на Android (`TrimTransparentTransformation`).
   - Обновлённый 4-символьный логотип SkyObs на рабочем столе и в шапке экрана.
   - Водяные знаки строго в нижней зоне по бокам от QR (вне имён и `SVO → FCO`).
   - Live Notification: кресло `💺 14A` / `💺🪟 14A`, ранний `BOARDING`, 35-минутное окно после прилёта до появления ленты багажа.
3. **Android Play AAB** (подписанный релизный бандл в `SkyObs-Play`) — оба пути:
   - `C:\Users\gena\AndroidStudioProjects\SkyObs-Play\app\build\outputs\bundle\play\app-play.aab`
   - `C:\Users\gena\AndroidStudioProjects\SkyObs-Play\docs\play\releases\4.0.38\SkyObs-play-4.0.38.aab`
   - Подготовить 6-язычные release notes (`<500` символов).
4. **Web Pages (`skyobs-pages.zip`)** — собрать `pages.py` + `verify-packages.py` и скопировать в `C:\Users\gena\AndroidStudioProjects\SkyGuardFlight\build\skyobs-pages.zip`.
5. **Открыть PR** `feat/4.0.37-p0-fixes` / `feat/4.0.38` → `main` по `.github/pull_request_template.md` и дождаться 4 зелёных проверок CI (`web`, `android`, `proxy`, `backend`).

---

## 2. Запуск WhatsApp-канала в продакшене (когда появятся реквизиты Meta)
Серверная и клиентская часть (`GET/POST /api/v1/whatsapp`, D1 `wa_phone` / `wa_window_until`, кнопка на `/track` на 10 языках) уже встроены в `4.0.38` и активируются автоматически без правки кода:
1. Зарегистрировать номер в Meta Business Portfolio и получить 4 секрета для Cloudflare Pages:
   - `WA_PHONE_NUMBER_ID`
   - `WA_ACCESS_TOKEN` (System User permanent token)
   - `WA_VERIFY_TOKEN`
   - `WA_BOT_PHONE` (E.164 без `+`)
2. Прописать Webhook URL `https://skyobs.fly/api/v1/whatsapp` в Meta Developer Console (событие `messages`).
3. Опционально (для уведомлений вне 24-часового окна, например отмены за 2 дня до вылета): утвердить 4 Meta Utility-шаблона (`skyobs_flight_subscribed`, `skyobs_flight_change`, `skyobs_flight_alert`, `skyobs_flight_arrived`) и добавить fallback на template message при `wa_window_until <= now`.

---

## 3. Дизайн-полировка и Penpot (следующая итерация `4.0.39`)
- Обновить доску `Логотип · SkyObs` в Penpot Cloud на финальный освежённый 4-символьный логотип (Obsidian-Graphite + Platinum + Champagne Gold) и убрать 4 старых концепта.
- Проверить в Penpot и на устройстве (светлая Delta и тёмная Graphite):
  - Единый рендер `apple-touch-icon.png` (180×180) и App Store иконки `1024×1024` без альфы из обновлённого `skyguard-web/icon.svg`.
  - Полировка экранов «Поиск» и «Настройки» на узком `320px` экране при `200%` шрифте.
- Перевод остальных строк `describeSeat` (`окно / проход / солнце слева`) в `PassEnrichment.kt` и `pass-enrich.mjs` на все 10 локалей (сейчас базово `ru`/`en`).

---

## 4. Кандидаты в `4.0.39` (после стабилизации `4.0.38`)
- **Пограничные сценарии пересадок**: автоматическое пересчитывание риска стыковки (MCT) при задержке первого сегмента с мгновенным тихим/громким алертом и подсветкой на клиентской странице `/track`.
- **iOS TestFlight**: генерация Xcode-проекта в `ios-capacitor/` на `macos-15` runner, настройка `Info.plist` и первого `ActivityKit` прототипа Live Activity.
