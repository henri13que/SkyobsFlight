// Lightweight RU/EN i18n engine for SkyObs Web (localStorage persisted, zero dependencies).
import { EXTRA_EN, extraPatterns } from './i18n-texts.mjs'
import { BCSM_PACKS } from './i18n-bcsm.mjs'
import { DE_ES_PACKS } from './i18n-de-es.mjs'
import { aircraftAgeText, statusEn, weatherEn, WEATHER_EN_TERMS } from './terms.mjs'

export const LANG_STORAGE_KEY = 'skyobs.lang.v1'
export const SUPPORTED_LANGS = ['ru', 'en', 'hr', 'bs', 'cnr-Latn', 'cnr-Cyrl', 'sr-Latn', 'sr', 'de', 'es']
export const PLANNED_LANGS = []

const EXTRA_PACKS = { ...BCSM_PACKS, ...DE_ES_PACKS }
function packFor(lang) {
  return EXTRA_PACKS[lang] || null
}
function mapEnToLang(enText, lang) {
  if (!enText || lang === 'en' || lang === 'ru') return enText
  const pack = packFor(lang)
  if (!pack) return enText
  if (Object.hasOwn(pack,enText)) return pack[enText]
  const lead = enText.match(/^\s*/)?.[0] || ''
  const trail = enText.match(/\s*$/)?.[0] || ''
  const trimmed = enText.trim()
  if (!trimmed) return enText
  if (Object.hasOwn(pack, trimmed)) return lead + pack[trimmed] + trail
  if (trimmed.includes(' · ')) {
    const parts = trimmed.split(' · ').map(part => Object.hasOwn(pack, part) ? pack[part] : part)
    const joined = parts.join(' · ')
    if (joined !== trimmed) return lead + joined + trail
  }
  return enText
}

export const WEB_DICT = {
  // Bottom nav
  'nav.flights': ['Рейсы', 'Flights'],
  'nav.boards': ['Аэропорты', 'Airports'],
  'nav.wallet': ['Кошелёк', 'Wallet'],
  'nav.search': ['Поиск', 'Search'],
  'nav.stats': ['Итоги', 'Stats'],
  // Header tooltips
  'hdr.links': ['Мои ссылки', 'My links'],
  'hdr.data': ['Данные и копии', 'Data & backups'],
  'hdr.api': ['Мои API', 'My APIs'],
  'hdr.modules': ['⚙ Настройки', '⚙ Settings'],
  'hdr.guide': ['Источники', 'Sources'],
  // Headings & primary actions
  'flights.title': ['Рейсы', 'Flights'],
  'flights.add': ['＋ Добавить', '＋ Add'],
  'flights.searchBtn': ['Поиск и табло', 'Search & boards'],
  'boards.title': ['Аэропорты', 'Airports'],
  'boards.refresh': ['Обновить', 'Refresh'],
  'boards.all': ['Все', 'All'],
  'boards.fav': ['Избранные', 'Favorites'],
  'search.title': ['Поиск', 'Search'],
  'search.manual': ['Ввести вручную', 'Enter manually'],
  'search.mode.number': ['По номеру', 'By number'],
  'search.mode.route': ['По маршруту', 'By route'],
  'search.mode.board': ['Табло', 'Board'],
  'search.submit': ['Найти', 'Search'],
  'stats.title': ['Итоги', 'Stats'],
  'stats.past': ['Прошлые', 'Past'],
  'stats.future': ['Будущие', 'Upcoming'],
  'date.yesterday': ['Вчера', 'Yesterday'],
  'date.today': ['Сегодня', 'Today'],
  'date.tomorrow': ['Завтра', 'Tomorrow'],
  'footer.sources': ['Справочник источников', 'Source directory'],
  // Settings hub & data center
  'hub.modules': ['Модули', 'Modules'],
  'hub.api': ['API и ключи', 'APIs & keys'],
  'hub.data': ['Данные и копии', 'Data & backups'],
  'hub.guide': ['Справочник', 'Guide'],
  'hub.links': ['Ссылки', 'Links'],
  'dh.title': ['Данные и копии', 'Data & backups'],
  'dh.expJournal': ['Экспорт .skyobs', 'Export .skyobs'],
  'dh.impJournal': ['Импорт .skyobs', 'Import .skyobs'],
  'dh.openStats': ['CSV и статистика', 'CSV & stats'],
  'dh.expWallet': ['Экспорт кошелька', 'Export wallet'],
  'dh.impWallet': ['Импорт кошелька', 'Import wallet'],
  'dh.expKeys': ['Выгрузить ключи', 'Export keys'],
  'dh.impKeys': ['Загрузить ключи', 'Import keys'],
  'dh.openKeys': ['Открыть Мои API', 'Open My APIs'],
  'builder.title': ['Мой SkyObs', 'My SkyObs'],
  'builder.save': ['Сохранить модули', 'Save modules'],
  'builder.cancel': ['Отменить выбор', 'Discard selection'],
  'keys.close': ['Применить и закрыть', 'Apply & close'],
}

// Comprehensive RU -> EN phrase map for static HTML and dynamic DOM content.
export const RU_TO_EN_EXACT = {
  "Источники и подключение": "Sources and setup",
  "Статус рейса, терминалы, выход, стойки и лента багажа.": "Flight status, terminals, gate, check-in desks and baggage belt.",
  "Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.": "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request.",
  "Введите личный ключ Direct API, номер рейса и дату вылета.": "Enter your personal Direct API key, flight number and departure date.",
  "Лимит на 30 дней": "30-day limit",
  "Использовано на этом устройстве": "Used on this device",
  "Лимит исчерпан или источник временно на паузе.": "Limit reached or source temporarily paused.",
  "Не удалось подтвердить лимит VariFlight MCP — локальное хранилище недоступно. Автоматический запрос отменён.": "Could not verify VariFlight MCP quota — local storage is unavailable. Automatic request cancelled.",
  'Форма интерфейса': 'Interface shape',
  'Чёткие линии': 'Clean lines',
  'Мягкие формы': 'Soft curves',
  // Titles & generic controls
  'SkyObs · Рейсы': 'SkyObs · Flights',
  'Рейс · SkyObs': 'Flight · SkyObs',
  'Настройки': 'Settings',
  '⚙ Настройки': '⚙ Settings',
  'Оформление': 'Appearance',
  'Как в системе': 'System',
  'Светлая': 'Light',
  'Тёмная': 'Dark',
  'Разделы': 'Sections',
  'Закрыть': 'Close',
  'Закрыть без применения ввода': 'Close without saving',
  'Отмена': 'Cancel',
  'Сохранить': 'Save',
  'Применить': 'Apply',
  'Применить и закрыть': 'Apply & close',
  'Далее': 'Next',
  'Назад': 'Back',
  'Обновить': 'Refresh',
  'Сбросить': 'Reset',
  'Удалить': 'Delete',
  'Изменить': 'Edit',
  'Копировать': 'Copy',
  'Скопировано': 'Copied',
  'Поделиться…': 'Share…',
  'Поделиться': 'Share',
  'Поделиться рейсом': 'Share flight',
  'Проверить': 'Check',
  'Найти': 'Search',
  'Добавить': 'Add',
  '＋ Добавить': '＋ Add',
  'Добавить рейс': 'Add flight',
  'Изменить рейс': 'Edit flight',
  'Ввести вручную': 'Enter manually',
  'Импорт .ics': 'Import .ics',
  'Открыть': 'Open',
  'Выбрать': 'Choose',
  'Загрузить': 'Load',
  'Сохранить и найти': 'Save & search',
  'Сохранить на устройстве': 'Save on device',
  'Удалить с устройства': 'Remove from device',
  'Забыть в сеансе': 'Forget for session',
  'Посмотреть пример': 'View sample flight',
  'Ваш первый маршрут': 'Your first itinerary',
  'Введите данные билета или откройте пример. Рейсы сохраняются в этом браузере.': 'Enter your ticket details or open a sample flight. Flights are saved locally in this browser.',
  'Проверяем доступ…': 'Checking access…',

  // Flight statuses & card labels
  'По расписанию': 'Scheduled',
  'По плану': 'Scheduled',
  'В полёте': 'In flight',
  'Вылетел': 'Departed',
  'Прибыл': 'Arrived',
  'Приземлился': 'Landed',
  'Задержан': 'Delayed',
  'Отменён': 'Cancelled',
  'Ожидается': 'Expected',
  'Регистрация': 'Check-in',
  'У гейта': 'At gate',
  'Посадка': 'Boarding',
  'Посадка окончена': 'Gate closed',
  'Выход закрыт': 'Gate closed',
  'Изменён маршрут': 'Diverted',
  'На подлёте': 'Approaching',
  'Приближается': 'Approaching',
  'Заход на посадку': 'Approaching',
  'Статус не получен': 'Status unavailable',
  'Подтверждённый этап рейса сохранён — более ранний статус другого источника не откатывает рейс и запускает перепроверку.': 'Confirmed flight stage kept — an earlier status from another source won’t roll the flight back and triggers a cross-check.',
  'Конфликт источников — сохранён подтверждённый этап, выполнена перепроверка.': 'Source conflict — confirmed stage kept, cross-check completed.',
  'Уведомления · локальные iOS': 'Notifications · local iOS',
  'Через 3 ч вылет %1$s (%2$s → %3$s)': 'Flight %1$s (%2$s → %3$s) departs in 3h',
  'Проверьте регистрацию, терминал и выход на посадку.': 'Check check-in, terminal and gate.',
  'Скоро посадка · %1$s (%2$s → %3$s)': 'Boarding soon · %1$s (%2$s → %3$s)',
  'Выход %1$s · проверьте табло аэропорта.': 'Gate %1$s · check the airport board.',
  'Проверьте выход на посадку на табло аэропорта.': 'Check your departure gate on the airport board.',
  'Завтра истекает бесплатная отмена': 'Free cancellation ends tomorrow',
  'Напоминания о рейсах и отмене броней (iOS)': 'Flight & booking cancellation reminders (iOS)',
  'Локальные офлайн-напоминания за 3 ч и 45 мин до вылета и за сутки до конца бесплатной отмены.': 'Local offline reminders 3h and 45m before departure and 24h before free cancellation ends.',
  'Локальные офлайн-напоминания отключены.': 'Local offline reminders are turned off.',
  'Разрешение на уведомления отключено в настройках iOS.': 'Notification permission is disabled in iOS Settings.',
  'До вылета': 'Until departure',
  'До прилёта': 'Until arrival',
  'Время прилёта прошло': 'Arrival time passed',
  'СНИМОК': 'SNAPSHOT',
  'ПРИМЕР': 'SAMPLE',
  'ВРУЧНУЮ': 'MANUAL',
  'Погода недоступна или устарела': 'Weather unavailable or stale',
  'Погода': 'Weather',
  'Погода (кэш)': 'Weather (cached)',
  'Скрыть погоду': 'Hide weather',
  'Борт': 'Aircraft',
  'Скрыть борт': 'Hide aircraft',
  'Детали': 'Details',
  'Скрыть детали': 'Hide details',
  'Посадочный': 'Boarding pass',
  'Посадочный талон': 'Boarding pass',
  'Табло': 'Board',
  'Аэропорт': 'Airport',
  'Вылет': 'Departure',
  'Прилёт': 'Arrival',
  'Вылеты': 'Departures',
  'Прилёты': 'Arrivals',
  'Направление': 'Direction',
  'Направление табло': 'Board direction',
  'Терминал': 'Terminal',
  'Терминал вылета': 'Departure terminal',
  'Терминал прилёта': 'Arrival terminal',
  'Выход': 'Gate',
  'Гейт': 'Gate',
  'Стойка': 'Check-in desk',
  'Багаж': 'Baggage',
  'Лента багажа': 'Baggage belt',
  'Место': 'Seat',
  'Пассажир': 'Passenger',
  'Источник': 'Source',
  'Последняя проверка': 'Last check',
  'Вручную · без онлайн-проверки': 'Manual · no live check',
  'Схема маршрута': 'Route map',
  'Расчётный прогресс': 'Estimated progress',
  'Необязательно': 'Optional',
  'Архив рейсов': 'Flight archive',

  // Boards & Airports
  'Табло и аэропорты': 'Boards & airports',
  'Статусы аэропортов, погода Open-Meteo и оперативные сообщения Росавиации (@favt_info).': 'Airport statuses, Open-Meteo weather, and live Rosaviatsiya (@favt_info) notices.',
  'Все': 'All',
  'Избранные': 'Favorites',
  'Поиск аэропорта': 'Search airport',
  'SVO, Пулково, Стамбул, JFK': 'SVO, Pulkovo, Istanbul, JFK',
  'Росавиация (@favt_info) · загрузка…': 'Rosaviatsiya (@favt_info) · loading…',
  'Открыть канал @favt_info ↗': 'Open @favt_info channel ↗',
  'Погода, воздух и световой день': 'Weather, air quality & daylight',
  'Прогноз на 5 дней': '5-day forecast',
  'Карточка аэропорта': 'Airport card',
  'Официальное табло ↗': 'Official board ↗',
  'Живое табло · VariFlight MCP': 'Live board · VariFlight MCP',
  'Открыть табло': 'Open board',
  'Маршрут': 'Directions',
  'Обзор': 'Overview',
  'Сводка': 'Summary',
  'Карта': 'Map',
  'Штатно': 'Normal',
  'Ограничения': 'Restricted',
  'Ограничения сняты': 'Restrictions lifted',
  'Открыт': 'Open',

  // Search tab & Finder dialog
  'Поиск': 'Search',
  'Поиск и табло': 'Search & boards',
  'Умный поиск: SU2404, SVO-IST или Москва': 'Smart search: SU2404, SVO-IST or Moscow',
  'Умный поиск: рейс, маршрут или аэропорт': 'Smart search: flight, route or airport',
  'Режим поиска': 'Search mode',
  'По номеру': 'By number',
  'По маршруту': 'By route',
  'Номер рейса': 'Flight number',
  'Откуда': 'From',
  'Куда': 'To',
  'Откуда · IATA': 'From · IATA',
  'Куда · IATA': 'To · IATA',
  'Поменять аэропорты местами': 'Swap airports',
  'Вчера': 'Yesterday',
  'Сегодня': 'Today',
  'Завтра': 'Tomorrow',
  'Другая дата': 'Other date',
  'Дата по местному времени': 'Local departure date',
  'Открыть OAG JSON': 'Open OAG JSON',
  'Или открыть ответ OAG · JSON до 2 МБ': 'Or open OAG response · JSON up to 2 MB',
  'Фильтр табло': 'Filter board',
  'Номер рейса, город или направление': 'Flight number, city, or destination',
  'Номер рейса, город или аэропорт': 'Flight number, city, or airport',
  'Яндекс Расписания · табло': 'Yandex Schedules · board',
  'Яндекс Расписания': 'Yandex Schedules',
  'ADSB.lol · без ключа': 'ADSB.lol · no key required',
  'Мои API': 'My APIs',
  'Время': 'Time zone',
  'Местное для каждого аэропорта': 'Local time at each airport',
  'Часовой пояс устройства': 'Device time zone',

  // Profile / Journal / Stats / Docs & Visas
  'Мой профиль': 'My profile',
  'Итоги': 'Stats',
  'Данные ▾': 'Data ▾',
  'Данные ▴': 'Data ▴',
  'Ваши отметки и импорт хранятся в этом браузере.': 'Your flights and imports are stored locally in this browser.',
  'Мои документы и визы': 'My documents & visas',
  '· РФ · тип паспорта не указан': '· RU · passport type not set',
  '🔒 Считывание нужно только для удобства ввода. Оно просто смотрит цифры в нижней строчке, чтобы подставить страну, месяц/год окончания или флаг визы — сам документ, ФИО, дата рождения и номер не сохраняются и никуда не отправляются.': '🔒 Scanning is only for quick input. It reads only the country, expiry month/year, or visa flag — the document itself, name, birth date, and number are never saved or sent anywhere.',
  'Строки MRZ паспорта или визы': 'Passport or visa MRZ lines',
  'Распознать и заполнить': 'Parse & fill',
  'Указать / поправить вручную (ролеты)': 'Set / edit manually',
  'Гражданство': 'Citizenship',
  'Гражданства': 'Citizenships',
  'Тип паспорта РФ': 'Russian passport type',
  'Срок действия паспорта:': 'Passport expiry:',
  'не указано': 'not specified',
  'Предыдущий месяц': 'Previous month',
  'Следующий месяц': 'Next month',
  'Месяц': 'Month',
  'Предыдущий год': 'Previous year',
  'Следующий год': 'Next year',
  'Год': 'Year',
  'Действующие визы / ВНЖ': 'Active visas / residence permits',
  'Действующие визы и ВНЖ': 'Active visas and residence permits',
  'Сохранить профиль': 'Save profile',
  'Прошлые': 'Past',
  'Будущие': 'Upcoming',
  'Поиск в статистике': 'Search stats',
  'Рейс, аэропорт, модель, борт': 'Flight, airport, aircraft model, reg',
  'Будущие планы актуальны?': 'Are upcoming plans still current?',
  'Выберите ответ': 'Select an option',
  'Нет, ничего не менять': 'No, keep as is',
  'Да, проверить и добавить в отслеживание': 'Yes, check and add to tracking',
  'Режим импорта': 'Import mode',
  'Дополнить без повторов': 'Append without duplicates',
  'Только обогатить · без новых строк': 'Enrich only · no new rows',
  'Заменить предыдущий импорт': 'Replace previous import',
  'Пропустить раздел': 'Skip section',
  'Перелёт в личном журнале': 'Flight in personal logbook',
  'Дата вылета': 'Departure date',
  'Вылет по местному времени': 'Departure (local time)',
  'Длительность в минутах': 'Duration (minutes)',
  'Авиакомпания': 'Airline',
  'Модель': 'Aircraft model',
  'Регистрация борта': 'Aircraft registration',
  'После правки запись защищена от замены через CSV.': 'Once edited, this entry is protected from CSV overwrite.',
  'Добавить перелёт вручную': 'Add flight manually',
  'Скачать историю myFlightradar24 ↗': 'Download myFlightradar24 history ↗',
  'Импорт CSV / TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · до 4 МБ': 'Import CSV / TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · up to 4 MB',
  'Импорт myFlightradar24 · CSV до 4 МБ': 'Import myFlightradar24 · CSV up to 4 MB',
  'Если файл недоступен в Telegram': 'If file picker is unavailable in Telegram',
  'Сохраните CSV в «Файлы» или «Загрузки». Если выбор по-прежнему недоступен, откройте CSV текстовым редактором и вставьте весь текст вместе с заголовком.': 'Save the CSV to Files or Downloads. If the picker is still unavailable, open the CSV in a text editor and paste the full text including the header row.',
  'Текст CSV': 'CSV text',
  'Проверить CSV': 'Verify CSV',
  'Экспорт .skyobs': 'Export .skyobs',
  'Импорт .skyobs': 'Import .skyobs',
  'Восстановить раздел': 'Restore section',
  'Отменить весь импорт': 'Undo entire import',
  'Аэропорты без координат': 'Airports missing coordinates',
  'Все годы': 'All years',
  'Перелёты': 'Flights',
  'Дистанция': 'Distance',
  'Время в небе': 'Time in air',
  'Аэропорты': 'Airports',
  'Авиакомпании': 'Airlines',
  'Страны': 'Countries',
  'Самолёты': 'Aircraft',
  'Маршруты': 'Routes',
  'Нет записей за выбранный период.': 'No flights for the selected period.',

  // Wallet
  'Кошелёк': 'Wallet',
  'Талоны': 'Passes',
  'Карты и брони': 'Cards & bookings',
  'Показать талон': 'Show boarding pass',
  'Выбрать талон': 'Choose a pass',
  'Кошелёк: посадочные, карты и проходы': 'Wallet: boarding passes, cards & lounges',
  'Импорт файла (.pkpass, PDF, фото)': 'Import file (.pkpass, PDF, photo)',
  'Сканировать код': 'Scan barcode',
  'Добавить вручную / вставить BCBP': 'Add manually / paste BCBP',
  'Добавить посадочный': 'Add boarding pass',
  'Посадочных пока нет': 'No boarding passes yet',
  'Импортируйте .pkpass, PDF, скриншот или отсканируйте QR/Aztec/PDF417.': 'Import a .pkpass, PDF, screenshot, or scan a QR / Aztec / PDF417 barcode.',
  'Показать код': 'Show code',
  'Скрыть код': 'Hide code',
  'На весь экран': 'Full screen',
  'Отслеживать рейс': 'Track flight',
  'Уже отслеживается': 'Already tracked',
  'Проверка документов и визы': 'Document & visa check',
  'Архив': 'Archive',
  'В архив': 'Archive',
  'Из архива': 'Unarchive',
  'Багаж и бирки': 'Baggage & tags',
  'Бизнес-залы и карты': 'Lounges & cards',
  'Профиль и карты лояльности': 'Profile & loyalty cards',
  'Резервная копия кошелька': 'Wallet backup',
  'Норма багажа': 'Baggage allowance',
  'Ручная кладь': 'Cabin bag',
  'Сдаваемый багаж': 'Checked bag',

  // Builder / Modules / Keys / Data Hub / Directory
  'Мой SkyObs': 'My SkyObs',
  'Всегда доступны ручное добавление рейсов, местное время, пересадки короче суток, личный профиль и импорт CSV. Выберите, чем дополнить карточку. Инструкции и условия подключения — ниже.': 'Manual flights, local times, connections under 24h, personal profile, and CSV import are always available. Choose extra modules below.',
  'Пример карточки': 'Card preview',
  'Схема Париж — Гонконг': 'Paris — Hong Kong route preview',
  'Париж · 22:00': 'Paris · 22:00',
  'Гонконг · 16:30 (+1)': 'Hong Kong · 16:30 (+1)',
  'Пересадка · HKG · 2 ч 10 мин': 'Connection · HKG · 2 h 10 m',
  'Как подключить': 'How to connect',
  'Состав списка меняется в «Мой SkyObs». Включите нужный источник и нажмите «Применить».': 'Manage available sources in "My SkyObs". Enable a source and click "Apply".',
  'Подключение': 'Connection mode',
  'Через SkyObs · рекомендуется': 'Via SkyObs proxy · recommended',
  'Напрямую · зависит от CORS': 'Direct · depends on CORS',
  'Никогда не вводите токен бота, пароль или client_secret.': 'Never enter a bot token, password, or client_secret.',
  'Запомнить на этом устройстве (только для личного браузера / Telegram)': 'Remember on this device (personal browser / Telegram only)',
  'Telegram SecureStorage · только это устройство. Для повторного использования нажмите «Загрузить». Отключение модуля не удаляет сохранённую копию.': 'Telegram SecureStorage · this device only. Click "Load" to reuse. Disabling a module does not erase the saved copy.',
  'Проверка источника': 'Test source',
  'Дата проверки': 'Test date',
  'Зашифрованный перенос ключей (.skyobs-keys) — один файл можно загружать сколько угодно раз в браузер и Telegram.': 'Encrypted key backup (.skyobs-keys) — reuse one file across browser, Telegram, and Android.',
  'Выгрузить ключи': 'Export keys',
  'Загрузить из файла': 'Import from file',
  'Выдать клиенту (JSON без пароля)': 'Share with client (unencrypted JSON)',
  'Экспорт JSON (открытый)': 'Export plain JSON',
  'Импорт JSON': 'Import JSON',
  'Данные и копии': 'Data & backups',
  'Единый центр резервных копий. Все файлы шифруются AES-256-GCM прямо в браузере и совместимы с Android APK.': 'Unified backup center. All files are encrypted with AES-256-GCM in your browser and compatible with Android APK.',
  'Пароль (от 12 символов)': 'Password (min 12 characters)',
  'Пароль шифрования (от 12 символов)': 'Encryption password (12+ chars)',
  'Шифруется AES-256-GCM локально · минимум 12 символов.': 'Encrypted locally with AES-256-GCM · at least 12 characters.',
  'Экспорт кошелька': 'Export wallet',
  'Импорт кошелька': 'Import wallet',
  'Повторить откат кошелька': 'Retry wallet rollback',
  'CSV и статистика': 'CSV & stats',
  'Загрузить ключи': 'Import keys',
  'Открыть Мои API': 'Open My APIs',
  'Один файл для браузера, Telegram Mini App и Android APK.': 'One file for browser, Telegram Mini App, and Android APK.',
  'Справочник источников': 'Source directory',
  'Для ручного ввода, импорта и статистики ключи не нужны. Для подключения откройте «Мой SkyObs», включите функцию и нажмите «Применить». Затем откройте «Мои API».': 'No API keys are needed for manual flights, import, or stats. To connect live sources, enable them in "My SkyObs" and add your key in "My APIs".',
  'Фильтр источников': 'Filter sources',
  'Например, погода или OAG': 'e.g. weather or OAG',
  'Совпадений нет. Попробуйте название сервиса.': 'No matches. Try a provider name.',
  'Борт и ICAO24': 'Aircraft & ICAO24',
  'ICAO24 (HEX, 6 символов)': 'ICAO24 (HEX, 6 chars)',
  'Позывной рейса (Callsign)': 'Flight callsign',
  'Год выпуска или дата первого полёта': 'Build year or first flight date',
  'Проверьте время и часовой пояс. Получатель увидит текст без автоматических обновлений.': 'Verify the time and time zone. The recipient will see static text without live updates.',
  'Неверный пароль или повреждённый файл .skyobs-wallet.': 'Wrong password or corrupted .skyobs-wallet file.',
}

const EXTRA_PATTERNS = extraPatterns(s => translateText(s, 'en'))

const RU_TO_EN_PATTERNS = [
  [/^Терм\.\s*(.+)$/, 'Term. $1'],
  [/^Терминал\s+(.+)$/, 'Terminal $1'],
  [/^Гейт\s+(.+)$/, 'Gate $1'],
  [/^Выход\s+(.+)$/, 'Gate $1'],
  [/^Место\s+(.+)$/, 'Seat $1'],
  [/^Стойка\s+(.+)$/, 'Check-in $1'],
  [/^Лента\s+(.+)$/, 'Belt $1'],
  [/^Регистрация до ≈\s*(.+?)\s*·\s*Посадка до ≈\s*(.+)$/, 'Check-in until ≈ $1 · Boarding until ≈ $2'],
  [/^Пересадка\s*·\s*(.+)$/, 'Connection · $1'],
  [/^Билет:\s*(.+?)\s*·\s*кодшер$/, 'Ticket: $1 · codeshare'],
  [/^Билет:\s*(.+)$/, 'Ticket: $1'],
  [/^Росавиация \(@favt_info\)\s*·\s*(.+)$/, 'Rosaviatsiya (@favt_info) · $1'],
  [/^Обновлено\s+(.+)$/, 'Updated $1'],
  [/^Вылет\s*·\s*(.+)$/, 'Departure · $1'],
  [/^Прилёт\s*·\s*(.+)$/, 'Arrival · $1'],
  [/^Часовой пояс\s*·\s*(.+)$/, 'Time zone · $1'],
  [/^Терминал прилёта\s*·\s*(.+)$/, 'Arrival terminal · $1'],
  [/^Учебный пример\s*·\s*(.+)$/, 'Sample flight · $1'],
  [/^Восстановлено:\s*багаж\s*(\d+),\s*лаунж\s*(\d+),\s*карточки\s*(\d+)$/, 'Restored: baggage $1, lounges $2, cards $3'],
  [/^Журнал перелётов\s*\((.+)\)$/, 'Flight logbook ($1)'],
  [/^Кошелёк и багаж\s*\((.+)\)$/, 'Wallet & baggage ($1)'],
  [/^Личные API-ключи\s*\((.+)\)$/, 'Personal API keys ($1)'],
  [/^ОТСЛЕЖИВАНИЕ РЕЙСА$/, 'FLIGHT TRACKING'],
]

// Inline token replacements for composite strings (durations, distances, badges).
function replaceInlineUnitsEn(s) {
  return s
    .replace(/(\d+)\s*д(?=\s|$|·)/g, '$1 d')
    .replace(/(\d+)\s*ч(?=\s|$|·)/g, '$1 h')
    .replace(/(\d+)\s*мин(?=\s|$|·)/g, '$1 m')
    .replace(/(\d+)\s*км(?=\s|$|·)/g, '$1 km')
    .replace(/·\s*схема(?=\s|$|·)/g, '· map')
    .replace(/Схема маршрута/g, 'Route diagram')
    .replace(/Факт\s*·/g, 'Actual ·')
    .replace(/Прогноз\s*·/g, 'Est. ·')
    .replace(/По плану\s+/g, 'Sched. ')
    .replace(/Турецкое время/g, 'Turkey Time')
    .replace(/Московское время/g, 'Moscow Time')
    .replace(/Минское время/g, 'Minsk Time')
    .replace(/Восточное время США/g, 'US Eastern Time')
    .replace(/Центральное время США/g, 'US Central Time')
    .replace(/Горное время США/g, 'US Mountain Time')
    .replace(/Тихоокеанское время/g, 'US Pacific Time')
    .replace(/Центральноевропейское/g, 'Central European Time')
    .replace(/Восточноевропейское/g, 'Eastern European Time')
    .replace(/Западноевропейское/g, 'Western European Time')
    .replace(/Персидский залив/g, 'Gulf Time')
    .replace(/Аравийское время/g, 'Arabia Time')
    .replace(/Гринвич/g, 'GMT')
    .replace(/Всемирное \(UTC\)/g, 'UTC')
    .replace(/·\s*ПЛАН(?=\s|$|·)/g, '· SCHEDULED')
    .replace(/·\s*обновлено\s+/g, '· updated ')
    .replace(/\(импорт\)/g, '(imported)')
    .replace(/До вылета/g, 'Until departure')
    .replace(/До прилёта/g, 'Until arrival')
    .replace(/Время прилёта прошло/g, 'Arrival time passed')
    .replace(/Без визы/g, 'Visa-free')
    .replace(/Нужна виза/g, 'Visa required')
    .replace(/Виза по прилёту/g, 'Visa on arrival')
    .replace(/Электронная виза/g, 'e-Visa')
    .replace(/Ограничения сняты/g, 'Restrictions lifted')
    .replace(/Ограничения/g, 'Restricted')
    .replace(/Штатно/g, 'Normal')
    .replace(/По расписанию/g, 'Scheduled')
    .replace(/В полёте/g, 'In flight')
    .replace(/Вылетел/g, 'Departed')
    .replace(/Приземлился/g, 'Landed')
    .replace(/Прибыл/g, 'Arrived')
    .replace(/Задержан/g, 'Delayed')
    .replace(/Отменён/g, 'Cancelled')
    .replace(/Посадка/g, 'Boarding')
    .replace(/Регистрация/g, 'Check-in')
    .replace(/Терм\.\s*/g, 'Term. ')
    .replace(/Гейт\s+/g, 'Gate ')
    .replace(/Вылеты/g, 'Departures')
    .replace(/Прилёты/g, 'Arrivals')
    .replace(/загрузка…/g, 'loading…')
    .replace(/нет сообщений/g, 'no notices')
    .replace(/м\/с(?=\s|$|·)/g, 'm/s')
    .replace(/км\/ч(?=\s|$|·)/g, 'km/h')
}

function extraText(s) {
  if (Object.hasOwn(EXTRA_EN, s)) return EXTRA_EN[s]
  for (const [re, rep] of EXTRA_PATTERNS) if (re.test(s)) return s.replace(re, rep)
}

function translateToEn(raw) {
  if (typeof raw !== 'string') return raw
  if (!/[А-Яа-яЁё]/.test(raw)) return raw
  const lead = raw.match(/^\s*/)?.[0] || ''
  const trail = raw.match(/\s*$/)?.[0] || ''
  const trimmed = raw.trim()
  if (!trimmed) return raw
  if (Object.prototype.hasOwnProperty.call(RU_TO_EN_EXACT, trimmed)) {
    return lead + RU_TO_EN_EXACT[trimmed] + trail
  }
  const extra = extraText(trimmed)
  if (extra !== undefined) return lead + extra + trail
  for (const [re, rep] of RU_TO_EN_PATTERNS) {
    if (re.test(trimmed)) {
      return lead + replaceInlineUnitsEn(trimmed.replace(re, rep)) + trail
    }
  }
  // A line of several texts: use the translation only when every part has one.
  if (trimmed.includes(' · ')) {
    const parts = trimmed.split(' · ').map(part => translateToEn(part)).join(' · ')
    if (!/[А-Яа-яЁё]/.test(parts)) return lead + parts + trail
  }
  const inline = replaceInlineUnitsEn(trimmed)
  if (inline !== trimmed) return lead + inline + trail
  return raw
}

export function translateText(raw, lang = getWebLang()) {
  if (lang === 'ru' || typeof raw !== 'string') return raw
  const en = translateToEn(raw)
  return lang === 'en' ? en : mapEnToLang(en, lang)
}

const ORIG_TEXT = new WeakMap()
const ORIG_ATTRS = new WeakMap()
const OBSERVERS = new WeakMap()
let translatingDom = false

// The saved pair holds the Russian source and what was shown for it. When the page has put
// a new text in the node since then, the pair is out of date and the new text is the source.
function switchText(saved, cur, lang, save) {
  const src = saved && saved.out === cur ? saved.src : cur
  if (lang === 'ru') {
    if (saved) save(undefined)
    return src
  }
  const out = translateText(src, lang)
  if (out !== src) save({ src, out })
  else if (saved) save(undefined)
  return out
}

const TEXT_ATTRS = ['placeholder', 'title', 'aria-label']
function translateAttrs(node, lang) {
  for (const attr of TEXT_ATTRS) {
    if (!node.hasAttribute?.(attr)) continue
    const cur = node.getAttribute(attr) || ''
    const map = ORIG_ATTRS.get(node) || {}
    const next = switchText(map[attr], cur, lang, saved => {
      map[attr] = saved
      ORIG_ATTRS.set(node, map)
    })
    if (next !== cur) node.setAttribute(attr, next)
  }
}

function translateNode(node, lang) {
  if (!node) return
  if (node.nodeType === 3) {
    if (node.parentElement && /^(SCRIPT|STYLE|CODE|PRE)$/i.test(node.parentElement.tagName)) return
    const cur = node.nodeValue || ''
    const next = switchText(ORIG_TEXT.get(node), cur, lang, saved => {
      if (saved) ORIG_TEXT.set(node, saved)
      else ORIG_TEXT.delete(node)
    })
    if (next !== cur) node.nodeValue = next
    return
  }
  if (node.nodeType !== 1) return
  // translate="no" marks quoted messages: a half-translated quote is worse than the original.
  if (node.id === 'langToggleBtn' || node.getAttribute?.('translate') === 'no' || /^(SCRIPT|STYLE)$/i.test(node.tagName)) return
  translateAttrs(node, lang)
  for (const child of node.childNodes || []) translateNode(child, lang)
}

export function translateTree(root, lang = getWebLang()) {
  if (!root || typeof root !== 'object') return
  translatingDom = true
  try { translateNode(root, lang) } finally { translatingDom = false }
}

function translateOwn(node, lang = getWebLang()) {
  if (node.nodeType === 3 || !node.childNodes?.length) translateNode(node, lang)
  else translateAttrs(node, lang)
}

function syncObserver(doc, lang) {
  if (typeof MutationObserver === 'undefined' || !doc?.body) return
  let obs = OBSERVERS.get(doc)
  if (lang !== 'ru') {
    if (!obs) {
      obs = new MutationObserver(mutations => {
        const curLang = getWebLang()
        if (translatingDom || curLang === 'ru') return
        translatingDom = true
        try {
          for (const m of mutations) {
            if (m.type === 'characterData' || m.type === 'attributes') translateOwn(m.target, curLang)
            else if (m.type === 'childList') {
              for (const n of m.addedNodes) translateNode(n, curLang)
            }
          }
        } finally { translatingDom = false }
      })
      OBSERVERS.set(doc, obs)
    }
    obs.observe(doc.body, { childList: true, subtree: true, characterData: true, attributes: true, attributeFilter: TEXT_ATTRS })
  } else if (obs) {
    obs.disconnect()
  }
}

// Static interface text of index.html, keyed by the Russian source text. Text nodes and
// title / placeholder / aria-label attributes are matched after whitespace is collapsed.
// The settings dialogs (UNTRANSLATED_DIALOGS) are translated by translateTree instead.
export const STATIC_EN = {
  "Источники и подключение": "Sources and setup",
  'Аэропорты': 'Airports',
  'Политика конфиденциальности': 'Privacy Policy',
  'Сообщить об ошибке': 'Report an issue',
  'Из брони': 'From booking',
  'Отель / Поезд / Бронь': 'Hotel / Train / Booking',
  'Дневник полётов: рейсы, посадочные и статистика в одном месте. Без аккаунта и рекламы. Живой статус — по желанию.': 'Flight logbook: flights, boarding passes and stats in one place. No account, no ads. Live status is optional.',
  'Состав списка меняется в «Мой SkyObs». Зелёная галочка — ключ добавлен или не нужен.': 'The list changes in My SkyObs. Green check — key saved or not required.',
  // Header, footer, navigation
  'Настройки': 'Settings',
  'Разделы': 'Sections',
  'Рейсы хранятся только в этом браузере.': 'Flights are stored only in this browser.',
  // Flights
  'Импорт .ics': 'Import .ics',
  'Ваш первый маршрут': 'Your first route',
  'Введите данные билета или откройте пример. Рейсы сохраняются в этом браузере.': 'Enter your ticket details or open the sample. Flights are saved in this browser.',
  'Посмотреть пример': 'View sample',
  'Добавить рейс': 'Add flight',
  'Номер рейса': 'Flight number',
  'Откуда · IATA': 'From · IATA',
  'Куда · IATA': 'To · IATA',
  'Время': 'Time',
  'Местное для каждого аэропорта': 'Local time at each airport',
  'Часовой пояс устройства': 'Device time zone',
  'Вылет': 'Departure',
  'Прилёт': 'Arrival',
  'Терминал прилёта': 'Arrival terminal',
  'Необязательно': 'Optional',
  'Сохранить': 'Save',
  'Отмена': 'Cancel',
  'Закрыть': 'Close',
  'Схема маршрута': 'Route diagram',
  'Расчётный прогресс': 'Estimated progress',
  'Поделиться рейсом': 'Share flight',
  'Проверьте время и часовой пояс. Получатель увидит текст без автоматических обновлений.': 'Check the time and time zone. The recipient sees plain text that does not update.',
  'Поделиться…': 'Share…',
  'Копировать': 'Copy',
  'Борт и ICAO24': 'Aircraft and ICAO24',
  'Задайте': 'Set',
  'один': 'one',
  'параметр вручную (': 'value manually (',
  'или позывной) — поиск в небе через': 'or callsign) and the search in the sky via',
  'выполнится без двойной проверки.': 'will run without the double check.',
  'ICAO24 (HEX, 6 символов)': 'ICAO24 (hex, 6 characters)',
  'Позывной рейса (Callsign)': 'Flight callsign',
  'Регистрация борта': 'Aircraft registration',
  'Год выпуска или дата первого полёта': 'Year built or first flight date',
  '2014 или 2014-05-01': '2014 or 2014-05-01',
  'Сохранить и найти': 'Save and find',
  'Сбросить': 'Reset',
  'Посадочный талон': 'Boarding pass',
  'Кошелёк: посадочные, карты и проходы': 'Wallet: boarding passes, cards and access',
  // Airports
  'Статусы аэропортов, погода Open-Meteo и оперативные сообщения Росавиации (@favt_info).': 'Airport status, Open-Meteo weather and live notices from Rosaviatsia (@favt_info).',
  'Поиск аэропорта': 'Find an airport',
  'SVO, Пулково, Стамбул, JFK': 'SVO, Pulkovo, Istanbul, JFK',
  'Росавиация (@favt_info) · загрузка…': 'Rosaviatsia (@favt_info) · loading…',
  'Открыть канал @favt_info ↗': 'Open the @favt_info channel ↗',
  'Аэропорт': 'Airport',
  'Погода, воздух и световой день': 'Weather, air and daylight',
  'Прогноз на 5 дней': '5-day forecast',
  'Табло': 'Board',
  'Назад': 'Back',
  'Направление': 'Direction',
  'Вылеты': 'Departures',
  'Прилёты': 'Arrivals',
  'Другая дата': 'Another date',
  'Живое табло · VariFlight MCP': 'Live board · VariFlight MCP',
  'Номер рейса, город или аэропорт': 'Flight number, city or airport',
  // Search
  'Поиск и табло': 'Search & boards',
  'Режим поиска': 'Search mode',
  'Источник': 'Source',
  'Яндекс Расписания · табло': 'Yandex Schedules · board',
  'Мои API': 'My APIs',
  'Откуда': 'From',
  'Куда': 'To',
  'Поменять аэропорты местами': 'Swap airports',
  'Направление табло': 'Board direction',
  'Дата по местному времени': 'Date in local time',
  'Карточка аэропорта': 'Airport card',
  'Открыть OAG JSON': 'Open OAG JSON',
  'Фильтр табло': 'Filter board',
  'Номер рейса, город или направление': 'Flight number, city or direction',
  'Или открыть ответ OAG · JSON до 2 МБ': 'Or open an OAG response · JSON up to 2 MB',
  // Totals
  'Данные ▾': 'Data ▾',
  'Ваши отметки и импорт хранятся в этом браузере.': 'Your entries and imports are stored in this browser.',
  'Год': 'Year',
  'Поиск в статистике': 'Search in stats',
  'Рейс, аэропорт, модель, борт': 'Flight, airport, model, registration',
  'Будущие планы актуальны?': 'Are the upcoming plans still valid?',
  'Выберите ответ': 'Choose an answer',
  'Нет, ничего не менять': 'No, change nothing',
  'Да, проверить и добавить в отслеживание': 'Yes, review and add to tracking',
  'Режим импорта': 'Import mode',
  'Дополнить без повторов': 'Add without duplicates',
  'Только обогатить · без новых строк': 'Only fill in details · no new rows',
  'Заменить предыдущий импорт': 'Replace the previous import',
  'Пропустить раздел': 'Skip this section',
  'Далее': 'Next',
  'Перелёт в личном журнале': 'Flight in your logbook',
  'Дата вылета': 'Departure date',
  'Вылет по местному времени': 'Departure, local time',
  'Длительность в минутах': 'Duration in minutes',
  'Авиакомпания': 'Airline',
  'Модель': 'Model',
  'После правки запись защищена от замены через CSV.': 'Once edited, the entry is protected from being replaced by a CSV import.',
  'Добавить перелёт вручную': 'Add a flight manually',
  'Скачать историю myFlightradar24 ↗': 'Download myFlightradar24 history ↗',
  'Импорт CSV / TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · до 4 МБ': 'Import CSV / TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · up to 4 MB',
  'Импорт myFlightradar24 · CSV до 4 МБ': 'Import myFlightradar24 · CSV up to 4 MB',
  'Если файл недоступен в Telegram': 'If Telegram cannot open the file',
  'Сохраните CSV в «Файлы» или «Загрузки». Если выбор по-прежнему недоступен, откройте CSV текстовым редактором и вставьте весь текст вместе с заголовком.': 'Save the CSV to Files or Downloads. If you still cannot select it, open the CSV in a text editor and paste all of the text, including the header row.',
  'Текст CSV': 'CSV text',
  'Проверить CSV': 'Check CSV',
  'Восстановить раздел': 'Restore section',
  'Отменить весь импорт': 'Undo the whole import',
  'Аэропорты без координат': 'Airports without coordinates',
  // Totals · documents and visas
  'Мои документы и визы': 'My documents and visas',
  '· РФ · тип паспорта не указан': '· Russia · passport type not set',
  '🔒 Считывание нужно только для удобства ввода. Оно просто смотрит цифры в нижней строчке, чтобы подставить страну, месяц/год окончания или флаг визы — сам документ, ФИО, дата рождения и номер': '🔒 Reading the code only saves typing. It looks at the bottom lines to fill in the country, the expiry month and year or the visa flag. The document itself, your name, date of birth and number are',
  'не сохраняются и никуда не отправляются': 'never saved or sent anywhere',
  'Строки MRZ паспорта или визы': 'MRZ lines of a passport or visa',
  'Распознать и заполнить': 'Read and fill in',
  'Указать / поправить вручную (ролеты)': 'Set or correct manually',
  'Гражданство': 'Citizenship',
  'Гражданства': 'Citizenships',
  'Тип паспорта РФ': 'Russian passport type',
  'Срок действия паспорта:': 'Passport valid until:',
  'не указано': 'not set',
  'Выбрать': 'Choose',
  'Предыдущий месяц': 'Previous month',
  'Месяц': 'Month',
  'Следующий месяц': 'Next month',
  'Предыдущий год': 'Previous year',
  'Следующий год': 'Next year',
  'Действующие визы / ВНЖ': 'Valid visas / residence permits',
  'Действующие визы и ВНЖ': 'Valid visas and residence permits',
  'Сохранить профиль': 'Save profile',
  'Умный поиск: SU2404, SVO-IST или Москва': 'Smart search: SU2404, SVO-IST or Moscow',
  'Умный поиск: рейс, маршрут или аэропорт': 'Smart search: flight, route or airport',
}

// Settings dialogs whose text comes from RU_TO_EN_EXACT and not from STATIC_EN.
export const UNTRANSLATED_DIALOGS = ['builder', 'keys', 'dataHub', 'directory']

const pairsByRu = new Map(Object.values(WEB_DICT))
export function staticEn(ru) {
  const key = String(ru || '').replace(/\s+/g, ' ').trim()
  return Object.hasOwn(STATIC_EN, key) ? STATIC_EN[key] : pairsByRu.get(key)
}

export function resolveLang(enOrLang = getWebLang()) {
  if (typeof enOrLang === 'string') return normalizeLang(enOrLang)
  if (!enOrLang) return 'ru'
  const cur = getWebLang()
  return cur === 'ru' ? 'en' : cur
}

let bosnianIntlLocale
export function intlLocale(lang = getWebLang()) {
  const l = normalizeLang(lang)
  if (l === 'en') return 'en-GB'
  if (l === 'bs' || l === 'cnr-Latn') {
    if (bosnianIntlLocale) return bosnianIntlLocale
    // Some browsers claim support for bs but return "M12" and English defaults.
    for (const code of ['bs','bs-Latn-BA']) {
      const month = new Intl.DateTimeFormat(code,{month:'long',timeZone:'UTC'}).format(Date.UTC(2020,11,1))
      if (/decembar/i.test(month) && new Intl.NumberFormat(code).format(2.9)==='2,9') return (bosnianIntlLocale = code)
    }
    return (bosnianIntlLocale = 'sr-Latn')
  }
  if (l === 'cnr-Cyrl') return 'sr-Cyrl'
  if (l === 'sr-Latn') return 'sr-Latn'
  if (l === 'sr') return 'sr-Cyrl'
  return l
}

// Statuses, weather and aircraft ages stay Russian in stored and published data.
// These helpers translate them only when they are shown.
export function statusLabel(status, en = getWebLang() !== 'ru') {
  const lang = resolveLang(en)
  if (lang === 'ru') return status || ''
  const out = statusEn(status)
  return lang === 'en' ? out : mapEnToLang(out, lang)
}

const routeTerms = {
  'ru': ["Схема · не трек", "К прилёту", "Ветер"],
  'en': ["Route map · not live track", "On arrival", "Wind"],
  'sr-Latn': ["Šema rute · bez praćenja uživo", "Pri dolasku", "Vetar"],
  'sr': ["Шема руте · без праћења уживо", "При доласку", "Ветар"],
  'cnr-Cyrl': ["Шема руте · без праћења уживо", "При доласку", "Вјетар"],
  'hr': ["Shema rute · bez praćenja uživo", "Pri dolasku", "Vjetar"],
  'de': ["Routenskizze · keine Live-Verfolgung", "Bei Ankunft", "Wind"],
  'es': ["Esquema de ruta · sin seguimiento en vivo", "A la llegada", "Viento"],
  'cnr-Latn': ["Šema rute · bez praćenja uživo", "Pri dolasku", "Vjetar"],
  'bs': ["Šema rute · bez praćenja uživo", "Pri dolasku", "Vjetar"],
}
export function routeMapLabel(lang = getWebLang()) {
  return (routeTerms[lang] || routeTerms.en)[0]
}

// Match once, longest phrase first, so "wind" cannot consume part of a longer warning.
const airportTerms = {
  'ru': ["Погода в норме", "Сложные метеоусловия", "Опасные явления", "ветер", "Сильный ветер", "Штормовой ветер", "порывы до", "Порывы ветра до", "видимость", "Очень низкая видимость", "низкая облачность", "Низкая облачность", "м", "м/с"],
  'en': ["Normal weather", "Difficult weather", "Hazardous weather", "wind", "Strong wind", "Storm-force wind", "gusts up to", "Wind gusts up to", "visibility", "Very low visibility", "low cloud", "Low cloud", "m", "m/s"],
  'de': ["Normale Wetterbedingungen", "Schwierige Wetterbedingungen", "Gefährliche Wetterbedingungen", "Wind", "Starker Wind", "Sturmwind", "Böen bis", "Windböen bis", "Sichtweite", "Sehr geringe Sichtweite", "tiefe Bewölkung", "Tiefe Bewölkung", "m", "m/s"],
  'es': ["Tiempo normal", "Condiciones meteorológicas adversas", "Fenómenos meteorológicos peligrosos", "viento", "Viento fuerte", "Viento de tormenta", "ráfagas de hasta", "Ráfagas de viento de hasta", "visibilidad", "Visibilidad muy reducida", "nubes bajas", "Nubes bajas", "m", "m/s"],
  'hr': ["Uobičajeni vremenski uvjeti", "Otežani vremenski uvjeti", "Opasne vremenske pojave", "vjetar", "Jak vjetar", "Olujni vjetar", "udari do", "Udari vjetra do", "vidljivost", "Vrlo slaba vidljivost", "niska naoblaka", "Niska naoblaka", "m", "m/s"],
  'sr-Latn': ["Uobičajeni vremenski uslovi", "Otežani vremenski uslovi", "Opasne vremenske pojave", "vetar", "Jak vetar", "Olujni vetar", "udari do", "Udari vetra do", "vidljivost", "Veoma slaba vidljivost", "niska oblačnost", "Niska oblačnost", "m", "m/s"],
  'sr': ["Уобичајени временски услови", "Отежани временски услови", "Опасне временске појаве", "ветар", "Јак ветар", "Олујни ветар", "удари до", "Удари ветра до", "видљивост", "Веома слаба видљивост", "ниска облачност", "Ниска облачност", "м", "м/с"],
  'cnr-Latn': ["Uobičajeni vremenski uslovi", "Otežani vremenski uslovi", "Opasne vremenske pojave", "vjetar", "Jak vjetar", "Olujni vjetar", "udari do", "Udari vjetra do", "vidljivost", "Veoma slaba vidljivost", "niska oblačnost", "Niska oblačnost", "m", "m/s"],
  'bs': ["Uobičajeni vremenski uslovi", "Otežani vremenski uslovi", "Opasne vremenske pojave", "vjetar", "Jak vjetar", "Olujni vjetar", "udari do", "Udari vjetra do", "vidljivost", "Veoma slaba vidljivost", "niska oblačnost", "Niska oblačnost", "m", "m/s"],
  'cnr-Cyrl': ["Уобичајени временски услови", "Отежани временски услови", "Опасне временске појаве", "вјетар", "Јак вјетар", "Олујни вјетар", "удари до", "Удари вјетра до", "видљивост", "Веома слаба видљивост", "ниска облачност", "Ниска облачност", "м", "м/с"],
}
const warningKeys = new Map([airportTerms.ru,airportTerms.en].flatMap(row=>row.map((term,i)=>[term,i])))
const warningPattern = new RegExp('(?<![\\p{L}\\p{N}])('+[...warningKeys.keys()].sort((a,b)=>b.length-a.length).join('|')+')(?![\\p{L}\\p{N}])','gu')
export function airportWarningLabel(text,lang=getWebLang()){
  const labels=airportTerms[lang] || airportTerms.en
  return String(text).replace(warningPattern,(term,match,offset,input)=>{
    // A standalone M can be a terminal or a name. Only localize metre units after a number.
    if((term==='m'||term==='м')&&!/\d\s*$/u.test(input.slice(0,offset)))return term
    return labels[warningKeys.get(term)]
  })
}

export function weatherLabel(text, en = getWebLang() !== 'ru') {
  const raw = String(text || '')
  const lang = resolveLang(en)
  if (!raw) return raw
  const [,arrival,wind] = routeTerms[lang] || routeTerms.en
  const prepared = raw.replace(/(^|[ ·/])(К прилёту|On arrival)(?= ·|$)/gi, (_,sep)=>sep+arrival)
    .replace(/(^.*% · )(ветер|wind)(?= [-+]?\d)/i, (_,sep)=>sep+wind)
    .replace(/\brain (?=\d+%)/gi, 'осадки ')
  if (lang === 'ru') return airportWarningLabel(prepared,lang)
  let out = airportWarningLabel(weatherEn(prepared),lang)
  if (lang === 'en') return out
  const pack = packFor(lang)
  if (!pack) return out
  for (const term of WEATHER_EN_TERMS) {
    if (!Object.hasOwn(pack, term)) continue
    const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
    const re = new RegExp(`(?<![A-Za-z])${escaped}(?![A-Za-z])`, 'gi')
    out = out.replace(re, pack[term])
  }
  return out
}

export function ageLabel(age, en = getWebLang() !== 'ru') {
  return aircraftAgeText(age,resolveLang(en))
}

const staticNodes = new WeakMap()
function collectStatic(doc) {
  const found = []
  const skip = new Set(UNTRANSLATED_DIALOGS)
  const walk = node => {
    if (node.nodeType === 3) {
      if (staticEn(node.data) !== undefined) found.push([node, null, node.data])
      return
    }
    if (node.nodeType === 1) {
      if (skip.has(node.id) || node.tagName === 'SCRIPT') return
      for (const attr of ['title', 'placeholder', 'aria-label']) {
        const v = node.getAttribute(attr)
        if (v && staticEn(v) !== undefined) found.push([node, attr, v])
      }
      if (node.tagName === 'TEMPLATE') walk(node.content)
    }
    for (const child of node.childNodes) walk(child)
  }
  walk(doc.body)
  return found
}

// The first call must run before any dynamic content is rendered, so that only
// text shipped in index.html is collected and user data is never touched.
function applyStatic(doc, lang) {
  if (!doc.body?.childNodes) return
  if (!staticNodes.has(doc)) staticNodes.set(doc, collectStatic(doc))
  for (const [node, attr, ru] of staticNodes.get(doc)) {
    const text = lang === 'ru' ? ru : ru.replace(/\S[\s\S]*\S|\S/, () => mapEnToLang(staticEn(ru), lang))
    if (attr) node.setAttribute(attr, text)
    else node.data = text
  }
}

function normalizeLang(v) {
  if (v === 'cnr') return 'cnr-Latn'
  return SUPPORTED_LANGS.includes(v) ? v : 'ru'
}

/** Maps a BCP-47 device/browser language tag (e.g. "en-US", "ru-RU", "sr-Latn-RS") to one of the 10 app locales, defaulting to English. */
export function detectSystemLang(navLang) {
  const s = String(navLang || '').trim()
  if (!s) return 'en'
  const low = s.toLowerCase()
  if (/^(?:ru|be|uk|kk|ky|uz|tg)(?:-|$)/.test(low)) return 'ru'
  if (/^hr(?:-|$)/.test(low)) return 'hr'
  if (/^bs(?:-|$)/.test(low)) return 'bs'
  if (/^cnr(?:-|$)/.test(low)) return /cyrl/.test(low) ? 'cnr-Cyrl' : 'cnr-Latn'
  if (/^sr(?:-|$)/.test(low)) return /latn/.test(low) ? 'sr-Latn' : 'sr'
  if (/^de(?:-|$)/.test(low)) return 'de'
  if (/^es(?:-|$)/.test(low)) return 'es'
  return 'en'
}

export function getWebLang() {
  try {
    const saved = localStorage.getItem(LANG_STORAGE_KEY)
    if (saved) return normalizeLang(saved)
  } catch {}
  if (typeof document !== 'undefined' && document.documentElement?.dataset?.platform === 'ios') {
    const nav = typeof navigator !== 'undefined' ? (navigator.languages?.[0] || navigator.language) : 'en'
    return detectSystemLang(nav)
  }
  return 'ru'
}

export function setWebLang(lang) {
  const next = normalizeLang(lang)
  try { localStorage.setItem(LANG_STORAGE_KEY, next) } catch {}
  return next
}

// Substitute once, after translation. Values may contain arbitrary user text.
export function uiFormat(template,...values) {
  return template.replace(/%(\d+)\$[sd]/g,(token,n)=>n>0&&n<=values.length?String(values[n-1]):token)
}

export function tr(ru, en, lang = getWebLang()) {
  if (lang === 'ru') return ru
  if (lang === 'en') return en
  return mapEnToLang(en, lang)
}

export function tKey(key, lang = getWebLang()) {
  const pair = WEB_DICT[key]
  if (!pair) return key
  if (lang === 'ru') return pair[0]
  if (lang === 'en') return pair[1]
  return mapEnToLang(pair[1], lang)
}

export function applyWebLang(doc = globalThis.document, lang = getWebLang()) {
  if (!doc?.querySelector) return
  doc.documentElement?.setAttribute?.('lang', lang)
  if (typeof doc.title === 'string' && doc.title) {
    doc.title = lang === 'ru' ? (doc.title === 'SkyObs · Flights' ? 'SkyObs · Рейсы' : doc.title) : translateText(doc.title, lang)
  }
  applyStatic(doc, lang)
  const setText = (sel, key) => {
    const el = doc.querySelector(sel)
    if (el) el.textContent = tKey(key, lang)
  }
  const setTitle = (sel, key) => {
    const el = doc.querySelector(sel)
    if (!el) return
    const v = tKey(key, lang)
    el.setAttribute('title', v)
    el.setAttribute('aria-label', v)
  }
  setText('#flightPage span', 'nav.flights')
  setText('#boardsTab span', 'nav.boards')
  setText('#walletTab span', 'nav.wallet')
  setText('#searchTab span', 'nav.search')
  setText('#stats span', 'nav.stats')
  setTitle('#agentPanel', 'hdr.links')
  setTitle('#dataHubBtn', 'hdr.data')
  setTitle('#settings', 'hdr.api')
  setTitle('#custom', 'hdr.modules')
  setText('#custom', 'hdr.modules')
  setTitle('#guideOpen', 'hdr.guide')
  setText('#flightHeading h1', 'flights.title')
  setText('#add', 'flights.add')
  setText('#search', 'flights.searchBtn')
  setText('#boardsTitle', 'boards.title')
  setText('#refreshBoards', 'boards.refresh')
  setText('#boardsAll', 'boards.all')
  setText('#boardsFav', 'boards.fav')
  setText('#searchTitle', 'search.title')
  setText('#searchManualBtn', 'search.manual')
  setText('[data-search-mode="number"]', 'search.mode.number')
  setText('[data-search-mode="route"]', 'search.mode.route')
  setText('[data-search-mode="board"]', 'search.mode.board')
  setText('#inlineSubmit', 'search.submit')
  setText('#statsTitle', 'stats.title')
  setText('#past', 'stats.past')
  setText('#future', 'stats.future')
  setText('[data-date-offset="-1"]', 'date.yesterday')
  setText('[data-date-offset="0"]', 'date.today')
  setText('[data-date-offset="1"]', 'date.tomorrow')
  setText('#allSources', 'footer.sources')
  setText('#dataHubTitle', 'dh.title')
  setText('#dhExportJournal', 'dh.expJournal')
  setText('#dhImportJournal', 'dh.impJournal')
  setText('#dhOpenStats', 'dh.openStats')
  setText('#dhExportWallet', 'dh.expWallet')
  setText('#dhExportKeys', 'dh.expKeys')
  setText('#dhImportKeys', 'dh.impKeys')
  setText('#dhOpenKeys', 'dh.openKeys')
  setText('#buildTitle', 'builder.title')
  setText('#saveSetup', 'builder.save')
  setText('#cancelSetup', 'builder.cancel')
  setText('#closeKeys', 'keys.close')
  const langBtn = doc.querySelector('#langToggleBtn')
  if (langBtn) langBtn.textContent = lang === 'ru' ? 'EN' : 'RU'
  const hubLabels = [
    tKey('hub.modules', lang),
    tKey('hub.api', lang),
    tKey('hub.data', lang),
    tKey('hub.guide', lang),
    tKey('hub.links', lang),
  ]
  for (const nav of doc.querySelectorAll?.('.settingsHubTabs') || []) {
    ;[...nav.children].forEach((btn, idx) => {
      if (hubLabels[idx]) btn.textContent = hubLabels[idx]
    })
  }
  if (doc.body) {
    translateTree(doc.body, lang)
    syncObserver(doc, lang)
  }
}

function ruUnit(n, one, few, many) {
  const mod100 = n % 100
  const mod10 = n % 10
  if (mod100 >= 11 && mod100 <= 14) return many
  if (mod10 === 1) return one
  if (mod10 >= 2 && mod10 <= 4) return few
  return many
}

export function formatBaggageRu(raw) {
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean) return 'Не указан в талоне'
  if (clean === 'NIL' || clean === 'NO' || clean === 'NON' || clean === 'NONE' || clean === '0' || clean === '00') {
    return 'Без багажа'
  }
  const mult = /^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$/.exec(clean)
  if (mult) {
    const count = Number(mult[1])
    const amount = Number(mult[2])
    const unit = mult[3]
    if (count === 0 || amount === 0) return 'Без багажа'
    if (unit === 'K' || unit === 'KG' || unit === 'КГ') {
      return `${count} × ${amount} кг (${count * amount} кг)`
    }
    if (unit === 'L' || unit === 'LB' || unit === 'LBS') {
      const approxKg = Math.round(amount * 0.453592)
      return `${count} × ${amount} фунтов (≈ ${approxKg} кг)`
    }
    const total = count * amount
    return `${total} ${ruUnit(total, 'место', 'места', 'мест')}`
  }
  const kg = /^(\d{1,2})\s*(?:K|KG|КГ)$/.exec(clean)
  if (kg) {
    const n = Number(kg[1])
    return n === 0 ? 'Без багажа' : `${n} кг`
  }
  const lb = /^(\d{1,2})\s*(?:L|LB|LBS)$/.exec(clean)
  if (lb) {
    const n = Number(lb[1])
    if (n === 0) return 'Без багажа'
    const approxKg = Math.round(n * 0.453592)
    return `${n} ${ruUnit(n, 'фунт', 'фунта', 'фунтов')} (≈ ${approxKg} кг)`
  }
  const pc = /^(\d{1,2})\s*(?:PC|P)$/.exec(clean)
  if (pc) {
    const n = Number(pc[1])
    if (n === 0) return 'Без багажа'
    return `${n} ${ruUnit(n, 'место', 'места', 'мест')}`
  }
  return String(raw).trim()
}

export function formatBaggageI18n(raw, lang = getWebLang()) {
  if (lang === 'ru') return formatBaggageRu(raw)
  const value = formatBaggageEnglish(raw)
  if (lang === 'en' || value === String(raw ?? '').trim()) return value
  if (value === 'No checked bag' || value === 'Not listed on pass') return tr('', value, lang)
  const pieces = /^(\d+) (pieces?)$/.exec(value)
  if (pieces) return pieces[1] + ' ' + tr('', pieces[2], lang)
  return value.replaceAll(' kg', ' ' + tr('кг', 'kg', lang))
    .replaceAll(' lb', ' ' + tr('фунт', 'lb', lang))
}

function formatBaggageEnglish(raw) {
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean) return 'Not listed on pass'
  if (clean === 'NIL' || clean === 'NO' || clean === 'NON' || clean === 'NONE' || clean === '0' || clean === '00') {
    return 'No checked bag'
  }
  const mult = /^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$/.exec(clean)
  if (mult) {
    const count = Number(mult[1])
    const amount = Number(mult[2])
    const unit = mult[3]
    if (count === 0 || amount === 0) return 'No checked bag'
    if (unit === 'K' || unit === 'KG' || unit === 'КГ') return `${count} × ${amount} kg (${count * amount} kg)`
    if (unit === 'L' || unit === 'LB' || unit === 'LBS') return `${count} × ${amount} lb (≈ ${Math.round(amount * 0.453592)} kg)`
    const total = count * amount
    return total === 1 ? '1 piece' : `${total} pieces`
  }
  const kg = /^(\d{1,2})\s*(?:K|KG|КГ)$/.exec(clean)
  if (kg) return Number(kg[1]) === 0 ? 'No checked bag' : `${Number(kg[1])} kg`
  const lb = /^(\d{1,2})\s*(?:L|LB|LBS)$/.exec(clean)
  if (lb) {
    const n = Number(lb[1])
    return n === 0 ? 'No checked bag' : `${n} lb (≈ ${Math.round(n * 0.453592)} kg)`
  }
  const pc = /^(\d{1,2})\s*(?:PC|P)$/.exec(clean)
  if (pc) {
    const n = Number(pc[1])
    return n === 0 ? 'No checked bag' : (n === 1 ? '1 piece' : `${n} pieces`)
  }
  return String(raw).trim()
}

const latinCityNames={
  "latin": {
    "moscow": "Moskva",
    "belgrad": "Beograd",
    "belgrade": "Beograd",
    "arnavutköy, istanbul": "Istanbul",
    "istanbul": "Istanbul",
    "paris": "Pariz",
    "vienna": "Beč",
    "london": "London",
    "munich": "Minhen",
    "rome": "Rim",
    "prague": "Prag",
    "warsaw": "Varšava",
    "athens": "Atina",
    "zurich": "Cirih",
    "copenhagen": "Kopenhagen",
    "budapest": "Budimpešta",
    "st. petersburg": "Sankt Peterburg",
    "cologne": "Keln",
    "brussels": "Brisel",
    "milan": "Milano",
    "lisbon": "Lisabon"
  },
  "de": {
    "moscow": "Moskau",
    "belgrad": "Belgrad",
    "belgrade": "Belgrad",
    "arnavutköy, istanbul": "Istanbul",
    "istanbul": "Istanbul",
    "paris": "Paris",
    "vienna": "Wien",
    "london": "London",
    "munich": "München",
    "rome": "Rom",
    "prague": "Prag",
    "warsaw": "Warschau",
    "athens": "Athen",
    "zurich": "Zürich",
    "copenhagen": "Kopenhagen",
    "budapest": "Budapest",
    "st. petersburg": "Sankt Petersburg",
    "cologne": "Köln",
    "brussels": "Brüssel",
    "milan": "Mailand",
    "lisbon": "Lissabon"
  },
  "es": {
    "moscow": "Moscú",
    "belgrad": "Belgrado",
    "belgrade": "Belgrado",
    "arnavutköy, istanbul": "Estambul",
    "istanbul": "Estambul",
    "paris": "París",
    "vienna": "Viena",
    "london": "Londres",
    "munich": "Múnich",
    "rome": "Roma",
    "prague": "Praga",
    "warsaw": "Varsovia",
    "athens": "Atenas",
    "zurich": "Zúrich",
    "copenhagen": "Copenhague",
    "budapest": "Budapest",
    "st. petersburg": "San Petersburgo",
    "cologne": "Colonia",
    "brussels": "Bruselas",
    "milan": "Milán",
    "lisbon": "Lisboa"
  },
  "hr": {
    "athens": "Atena",
    "munich": "München",
    "zurich": "Zürich",
    "cologne": "Köln",
    "brussels": "Bruxelles",
    "milan": "Milano"
  }
}
const [cityNames,cityLetters]=[
  {
    "moscow": "Москва",
    "belgrade": "Београд",
    "beograd": "Београд",
    "st petersburg": "Санкт Петербург",
    "saint petersburg": "Санкт Петербург",
    "st. petersburg": "Санкт Петербург",
    "vienna": "Беч",
    "rome": "Рим",
    "athens": "Атина",
    "paris": "Париз",
    "istanbul": "Истанбул",
    "munich": "Минхен",
    "london": "Лондон",
    "new york": "Њујорк",
    "new york city": "Њујорк",
    "barcelona": "Барселона",
    "madrid": "Мадрид",
    "prague": "Праг",
    "podgorica": "Подгорица",
    "tivat": "Тиват",
    "wien": "Беч",
    "venice": "Венеција",
    "warsaw": "Варшава",
    "budapest": "Будимпешта",
    "thessaloniki": "Солун",
    "skopje": "Скопље",
    "zurich": "Цирих",
    "zürich": "Цирих",
    "copenhagen": "Копенхаген",
    "brussels": "Брисел",
    "lisbon": "Лисабон",
    "milan": "Милано",
    "ljubljana": "Љубљана",
    "sarajevo": "Сарајево",
    "nis": "Ниш",
    "niš": "Ниш",
    "tirana": "Тирана",
    "dubai": "Дубаи",
    "antalya": "Анталија",
    "sochi": "Сочи",
    "singapore": "Сингапур",
    "yekaterinburg": "Екатеринбург",
    "ekaterinburg": "Екатеринбург",
    "tokyo": "Токио",
    "beijing": "Пекинг",
    "shanghai": "Шангај",
    "los angeles": "Лос Анђелес",
    "miami": "Мајами",
    "doha": "Доха",
    "kyiv": "Кијев",
    "kiev": "Кијев",
    "sofia": "Софија",
    "bucharest": "Букурешт",
    "san francisco": "Сан Франциско",
    "bangkok": "Бангкок",
    "larnaca": "Ларнака",
    "banja luka": "Бања Лука",
    "pristina": "Приштина",
    "prishtina": "Приштина",
    "kraljevo": "Краљево",
    "zagreb": "Загреб",
    "dusseldorf": "Диселдорф",
    "düsseldorf": "Диселдорф",
    "berlin": "Берлин",
    "hamburg": "Хамбург",
    "palma de mallorca": "Палма де Мајорка",
    "stockholm": "Стокхолм",
    "tbilisi": "Тбилиси",
    "yerevan": "Јереван",
    "kazan": "Казањ",
    "frankfurt": "Франкфурт",
    "frankfurt am main": "Франкфурт",
    "belgrad": "Београд",
    "arnavutköy, istanbul": "Истанбул",
    "istanbul, pendik": "Истанбул",
    "skoplje": "Скопље",
    "dubrovnik": "Дубровник",
    "pula": "Пула",
    "zadar": "Задар",
    "split": "Сплит",
    "rijeka": "Ријека",
    "osijek": "Осијек",
    "maribor": "Марибор",
    "malmö": "Малме",
    "florence": "Фиренца",
    "naples": "Напуљ",
    "geneva": "Женева",
    "kraków": "Краков",
    "krakow": "Краков",
    "kosice": "Кошице",
    "nice": "Ница",
    "lyon": "Лион",
    "prishtinë": "Приштина",
    "ankara": "Анкара",
    "cologne": "Келн",
    "tuzla": "Тузла",
    "dublin": "Даблин",
    "amsterdam": "Амстердам",
    "chicago": "Чикаго",
    "baku": "Баку",
    "new delhi": "Њу Делхи",
    "toronto": "Торонто",
    "helsinki": "Хелсинки",
    "dortmund": "Дортмунд",
    "valencia": "Валенсија",
    "manchester": "Манчестер",
    "birmingham": "Бирмингем",
    "bratislava": "Братислава",
    "bologna": "Болоња",
    "oslo": "Осло",
    "brno": "Брно",
    "heraklion": "Ираклион",
    "basel": "Базел",
    "malaga": "Малага",
    "málaga": "Малага",
    "salzburg": "Салцбург",
    "kotor": "Котор",
    "mostar": "Мостар",
    "khimki": "Химки",
    "rostov-on-don": "Ростов на Дону",
    "brønnøy": "Брене",
    "bodø": "Буде",
    "breiðdalsvík": "Брејдалсвик",
    "egilsstaðir": "Егилстадир",
    "førde": "Ферде",
    "florø": "Флоре",
    "grundarfjörður": "Грундарфјордур",
    "ørsta": "Ерста",
    "ísafjörður": "Исафјордур",
    "łódź": "Лођ",
    "laçın": "Лачин",
    "mosjøen": "Мушен",
    "reykjahlíð": "Рејкјахлид",
    "şırnak": "Ширнак",
    "norðfjörður": "Нордфјордур",
    "ólafsfjörður": "Олафсфјордур",
    "ørland": "Ерланд",
    "røst": "Рест",
    "røros": "Рерос",
    "rørvik": "Рервик",
    "sauðárkrókur": "Саударкрокур",
    "siglufjörður": "Сиглуфјордур",
    "sørkjosen": "Серћосен",
    "svolvær": "Сволвер",
    "þingeyri": "Тингејри",
    "þórshöfn": "Торсхебн",
    "tromsø": "Тромсе",
    "vardø": "Варде",
    "vadsø": "Вадсе",
    "vopnafjörður": "Вопнафјордур",
    "wrocław": "Вроцлав"
  },
  {
    "dž": "џ",
    "lj": "љ",
    "nj": "њ",
    "sh": "ш",
    "ch": "ч",
    "zh": "ж",
    "kh": "х",
    "ph": "ф",
    "th": "т",
    "ck": "к",
    "qu": "кв",
    "нь": "њ",
    "ль": "љ",
    "a": "а",
    "b": "б",
    "c": "ц",
    "d": "д",
    "e": "е",
    "f": "ф",
    "g": "г",
    "h": "х",
    "i": "и",
    "j": "ј",
    "k": "к",
    "l": "л",
    "m": "м",
    "n": "н",
    "o": "о",
    "p": "п",
    "q": "к",
    "r": "р",
    "s": "с",
    "t": "т",
    "u": "у",
    "v": "в",
    "w": "в",
    "x": "кс",
    "y": "и",
    "z": "з",
    "č": "ч",
    "ć": "ћ",
    "š": "ш",
    "ž": "ж",
    "đ": "ђ",
    "ы": "и",
    "ь": "",
    "ъ": "",
    "я": "ја",
    "ю": "ју",
    "ё": "јо",
    "й": "ј",
    "э": "е",
    "щ": "шч",
    "Dž": "Џ",
    "Lj": "Љ",
    "Nj": "Њ",
    "Sh": "Ш",
    "Ch": "Ч",
    "Zh": "Ж",
    "Kh": "Х",
    "Ph": "Ф",
    "Th": "Т",
    "Ck": "К",
    "Qu": "Кв",
    "Нь": "Њ",
    "Ль": "Љ",
    "A": "А",
    "B": "Б",
    "C": "Ц",
    "D": "Д",
    "E": "Е",
    "F": "Ф",
    "G": "Г",
    "H": "Х",
    "I": "И",
    "J": "Ј",
    "K": "К",
    "L": "Л",
    "M": "М",
    "N": "Н",
    "O": "О",
    "P": "П",
    "Q": "К",
    "R": "Р",
    "S": "С",
    "T": "Т",
    "U": "У",
    "V": "В",
    "W": "В",
    "X": "Кс",
    "Y": "И",
    "Z": "З",
    "Č": "Ч",
    "Ć": "Ћ",
    "Š": "Ш",
    "Ž": "Ж",
    "Đ": "Ђ",
    "Ы": "И",
    "Ь": "",
    "Ъ": "",
    "Я": "Ја",
    "Ю": "Ју",
    "Ё": "Јо",
    "Й": "Ј",
    "Э": "Е",
    "Щ": "Шч",
    "ø": "е",
    "Ø": "Е",
    "ð": "д",
    "Ð": "Д",
    "ł": "л",
    "Ł": "Л",
    "ı": "и",
    "æ": "е",
    "Æ": "Е",
    "þ": "т",
    "Þ": "Т"
  }
]
export function cityLabel(catalog,code,lang=getWebLang()){
  const base=catalog?.airports?.[code]?.[0]||'',ru=catalog?.ru?.[code]?.[0]||''
  if(lang==='ru')return ru||base
  const key=base.trim().toLowerCase()
  if(!['sr','cnr-Cyrl'].includes(lang)){
    const common=['hr','bs','cnr-Latn','sr-Latn'].includes(lang)?latinCityNames.latin:null
    const names=latinCityNames[lang]
    if(names&&Object.hasOwn(names,key))return names[key]
    if(common&&Object.hasOwn(common,key))return common[key]
    return base||ru
  }
  const known=cityNames[base.trim().toLowerCase()]
  if(known)return known
  const src=/[\u0400-\u04ff]/.test(ru)?ru:base||ru
  let result=''
  for(let i=0;i<src.length;i++){
    const pair=i+1<src.length?cityLetters[src.slice(i,i+2)]:undefined
    result+=pair??cityLetters[src[i]]??cityLetters[src[i].normalize('NFD')[0]]??src[i]
    if(pair!==undefined)i++
  }
  return result
}

// A calendar date has no timezone. Never shift it when the device changes timezone.
export function calendarDate(iso,lang=getWebLang(),{compact=false}={}){
  if(!/^\d{4}-\d{2}-\d{2}$/.test(iso))return iso||''
  const day=new Date(iso+'T12:00:00Z')
  if(!Number.isFinite(day.valueOf())||day.toISOString().slice(0,10)!==iso)return iso
  const format=compact ? {day:'numeric',month:'short'} : {year:'numeric',month:'2-digit',day:'2-digit'}
  return new Intl.DateTimeFormat(intlLocale(lang),{...format,timeZone:'UTC'}).format(day)
}
