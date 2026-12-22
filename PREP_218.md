# SkyGuard Flight 2.18.0 (314). Подготовка от 13 декабря 2026 года

Для разработки прогноза, палитр и локальных тестов новых адаптеров регистрации не нужны. Реальный пилот зависит от доступа к данным. Аккаунты, ключи, подписки и остатки квот пользователя не проверялись. Платные запросы не выполнялись.

## Табло и доступ

| Задача | Что нужно | Решение для пилота |
| --- | --- | --- |
| Базовые расписания | Действующий ключ Яндекс Расписаний, если используется этот источник | Проверить LED как контрольный пример. Сохранить ссылку на сайт аэропорта и атрибуцию. |
| LHR, LGW, TGD, TIV, IST, SAW | Проверить текущую подписку AeroDataBox в RapidAPI, доступ к FIDS, стоимость обращения, лимиты и условия кэширования | [FIDS](https://aerodatabox.com/realtive-fids/) уже объявлен в ApiModels.kt, в сборке 314 airportFids вызывается вручную для текущей местной даты. Для первого сравнения выбрать один аэропорт и ограниченное окно. Покрытие всех шести ещё не подтверждено. |
| Heathrow | [Продукт Flights](https://developer.heathrow.com/api-flights), [регистрация](https://developer.heathrow.com/signup) | Опционально для LHR. Уточнить выдачу доступа, цену, лимит, атрибуцию и возможность показа в приложении через website@heathrow.com. Доступ к LGW не предполагать. |
| Turkish Airlines | [Get Timetable](https://developer.apim.turkishairlines.com/), [условия доступа](https://developer.apim.turkishairlines.com/howto) | Опционально для маршрутов TK. Создать приложение Test Plan, затем отдельное приложение и согласование Production Plan. OAuth Client Credentials хранить на сервере. Это не полное табло IST или SAW. |
| Черногория | [Аэропорты Черногории](https://montenegroairports.com/en/podgorica-airport/destinations/) | Официальные страницы для сверки. Публичный API с подтверждёнными условиями повторного использования для TGD/TIV не найден. |
| Тест второго провайдера | [Avinor](https://partner.avinor.no/en/services/flight-data/) | Публичная XML-выдача Норвегии для технической проверки. Перед публикацией проверить условия использования и указания источника. Не закрывает целевые аэропорты. |

[Окно FIDS](https://aerodatabox.com/pricing/) зависит от тарифа. В проекте по умолчанию начало за 120 минут до запроса, длительность 720 минут, оба направления. Такой ответ нельзя показывать как полные сутки. Проверять границы по локальной дате, включая дни перехода на летнее время. Яндекс остаётся основным, резерв для пилота запускать вручную. Не считать 401/403/429, ошибку страницы и тайм-аут отсутствием рейсов. Для каждого аэропорта записать время, направление, число строк, расхождения с официальным табло и фактический расход квоты. Вручную сравниваем сегодня. Завтра и через неделю проверяем только источники с соответствующим горизонтом.

## Прогноз на прилёт

Для некоммерческого прототипа [Open-Meteo](https://open-meteo.com/en/pricing) доступен без ключа. У бесплатного сервиса лимит 10 000 обращений в день. Для коммерческого использования облачного API нужен соответствующий тариф. Сохранить атрибуцию.

Модель OpenMeteoHourly уже есть, но запрос в OpenMeteoWeather.kt не передаёт hourly. Добавить temperature_2m и precipitation_probability к имеющемуся запросу. Обновить формат ключа кэша, чтобы старый ответ без почасовых значений не считался полным. Привязать прогноз к моменту прилёта и зоне назначения. Учитывать, что [вероятность осадков](https://open-meteo.com/en/docs) описывает предшествующий час. Для 15:35 выбирать интервал 15:00–16:00. Не подменять неизвестное значение нулём. Проверить переход через полночь, повтор часа, задержку с переносом даты и отсутствие прогноза. Показывать в существующем блоке погоды за пределами лицевой части.

## Два цвета для талона

[Локальные образцы](PALETTES_218.html) показывают варианты, а не утверждённые фирменные спецификации. Сравнение по относительной яркости sRGB. Для обычного текста выбрана граница контраста 4,5 к 1. При недостаточном контрасте второй цвет оставить только для декоративных деталей. Основной текст, место и гейт должны оставаться читаемыми. Белое поле и графику кода не перекрашивать.

| Компания | Код | Фон | Акцент | Контраст пары | Цвет названия | Основание |
| --- | --- | --- | --- | ---: | --- | --- |
| Wizz Air | W6 / W4 / W9 | #D3007F | #312782 | 2.34 | #FFFFFF | [справочник](https://colorcodehub.com/brand/wizz-air), сравнить с #C6007E из 2.17.4 |
| Ryanair | FR | #073590 | #F1C933 | 6.84 | #F1C933 | [справочник](https://www.colors.gallery/ryanair), уже в 2.17.4 |
| Air Serbia | JU | #002E5D | #E3001F | 2.77 | #FFFFFF | [брендбук, с. 7](https://www.airserbia.com/Documents/air-serbia-brand-book.pdf#page=7), красный для акцента |
| Lufthansa | LH | #02225F | #FFAD00 | 8.04 | #FFAD00 | [синий и жёлтый](https://newsroom.lufthansagroup.com/en/heritage-meets-the-future-lufthansa-presents-a-new-brand-design/), оттенки пробные |
| Turkish Airlines | TK | #CE1E23 | #FFFFFF | 5.48 | #FFFFFF | локальная выборка, сравнить с текущим #AB1527 |
| Emirates | EK | #D71A21 | #FFFFFF | 5.17 | #FFFFFF | [справочник](https://brandcolor.dev/brands/emirates), золотой пока не подтверждён |
| Qatar Airways | QR | #5B0033 | #D5D5D5 | 9.59 | #D5D5D5 | [цветовая схема](https://www.qatarairways.com/content/dam/tradepartners/pdf-files/Brand-Elements_Section-1.pdf#page=7), оттенки пробные |
| easyJet | U2 | #FF6600 | #FFFFFF | 2.94 | #000000 | [образец](https://imgcolorpicker.org/brand-colors/easyjet/), для текста нужен тёмный цвет |
| Аэрофлот | SU | #01529B | #FF8200 | 3.15 | #FFFFFF | локальный синий, оранжевый пробный, [сверка](https://www.aeroflot.ru/about/logo/) |
| Air Montenegro | 4O / MNE | #25265E | #FFFFFF | 13.84 | #FFFFFF | [логотип](https://airmontenegro.com/en/logo-brandbook/), пробная пара, код требует проверки |

**Конфликт Air Montenegro.** [IATA](https://www.iata.org/en/about/members/airline-list/air-montenegro/589/) указывает 4O/MNE, а локальный airline-registry-optd.csv содержит 4O/AIJ Interjet. Различать по ICAO, подтверждённому перевозчику и периоду действия записи. При конфликте оставить нейтральную палитру. Цвета Air Montenegro пока приблизительные, загрузить оригинальный PNG для измерения с сервера не удалось.

Палитры хранить локально. Для остальных перевозчиков сохранить действующий одноцветный каталог. Не менять макет, масштаб штрихкода или содержимое талона. Проверить светлую и тёмную темы, разные форматы и смену пассажира.

## Пробные знаки в debug

Контуры SVG из [Simple Icons](https://github.com/simple-icons/simple-icons/tree/develop/icons) перенесены в VectorDrawable. Цвет задаёт шапка талона. Имена исходников соответствуют суффиксам sg_logo_ в app/src/debug/res/drawable. [Оговорки проекта о товарных знаках](https://github.com/simple-icons/simple-icons/blob/develop/DISCLAIMER.md). Перед публикацией проверить правила каждого бренда. В release используется вариант без знаков.

- [aeroflot.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/aeroflot.svg)
- [easyjet.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/easyjet.svg)
- [emirates.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/emirates.svg)
- [lufthansa.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/lufthansa.svg)
- [qatarairways.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/qatarairways.svg)
- [ryanair.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/ryanair.svg)
- [turkishairlines.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/turkishairlines.svg)
- [wizzair.svg](https://github.com/simple-icons/simple-icons/blob/develop/icons/wizzair.svg)

### Полный каталог для debug

[Галерея 927 кодов](LOGOS_218.html) открывается рядом с каталогом проекта. [Снимок исходных изображений](https://github.com/spydogenesis/airlines-logo/tree/8c5f1ae3d25538bd1b649a7ad85b902528c612b6/airlines-logo/200x200_v2) содержит все 897 кодов из первой редакции. Из 1 087 файлов 506 — одна повторяющаяся заглушка. Подставлено 346 PNG из первой редакции, исключены спорные 4O и MW. Осталось 927 кодов и 876 уникальных PNG. PNG хранятся без изменений в app/src/debug/assets/airline_marks. Проверено декодирование всех файлов, визуально просмотрены 53. Каталог может содержать прежние знаки или переиспользованные коды. Товарные знаки принадлежат соответствующим владельцам. Права на публикацию не подтверждены.

Приоритет у восьми векторных знаков. Для остальных сначала читается локальный файл по IATA, затем кэш Coil. При отсутствии изображения кнопка загрузки предлагает отдельный запрос к jsDelivr за актуальным PNG по коду компании. Сервис видит IP и код. Кэш может очищаться системой. Для неоднозначного 4O загрузка пропускается.

### Общий бренд

Идентификатор оформления выбирается в boardingBrand. FR/RK, W6/W4/W9/5W, U2/EC/DS, DY/D8, HV/TO, JQ/GK/3K, AirAsia и LATAM используют общий бренд в пределах соответствующей группы. Основание — идентичность файлов в снимке и данные справочника. Для операторов группы [Ryanair](https://careers.ryanair.com/group-airlines/) RR, AL и LW оформление Ryanair включается при явном названии Ryanair. Идентификация рейса не меняется. Исторические коды и актуальность знаков требуют сверки перед публикацией.
