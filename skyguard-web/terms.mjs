// Flight statuses and weather stay Russian in stored and published data. Pages and the
// Telegram bot translate them only when they are shown.
const STATUS_EN = {
  'Прибыл': 'Arrived', 'В полёте': 'In flight', 'Вылетел': 'Departed', 'По расписанию': 'Scheduled', 'Задержан': 'Delayed',
  'Отменён': 'Cancelled', 'Приземлился': 'Landed', 'Ожидается': 'Expected', 'Регистрация': 'Check-in', 'У гейта': 'At gate',
  'Отход от гейта': 'Off gate', 'Посадка': 'Boarding', 'Изменён маршрут': 'Diverted', 'Статус не получен': 'Status unavailable',
  'На подлёте': 'Approaching', 'Приближается': 'Approaching', 'Заход на посадку': 'Approaching', 'Выход закрыт': 'Gate closed',
  'Ушёл на запасной': 'Diverted', 'Инцидент': 'Incident', 'Статус не передан': 'Status unavailable',
}
const WEATHER_EN = {
  'Ясно': 'Clear', 'Малооблачно': 'Partly cloudy', 'Пасмурно': 'Overcast', 'Туман': 'Fog', 'Морось': 'Drizzle',
  'Дождь': 'Rain', 'Снег': 'Snow', 'Гроза': 'Thunderstorm', 'м/с': 'm/s',
}

export function statusEn(status) {
  return STATUS_EN[status] || status || ''
}

export function weatherEn(text) {
  return String(text || '').replace(/[а-яё]+(?:\/с)?/gi, word => WEATHER_EN[word] || word)
}
