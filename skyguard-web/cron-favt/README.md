# Проверка Росавиации каждые 5 минут (Cloudflare Cron)

Worker `skyobs-favt-cron` каждые 5 минут вызывает `https://skyobs.pages.dev/api/v1/favt`. Сайт читает `@favt_info` и отправляет подписчикам в Telegram уведомления по вылетам из РФ.

GitHub Actions (`.github/workflows/favt-ping.yml`) остаётся только запасным вариантом: GitHub задерживает и пропускает запуски по расписанию.

## Развернуть

Нужны Node.js и доступ к аккаунту Cloudflare, где находится проект Pages `skyobs`. Секреты для проверки Росавиации не нужны.

```powershell
cd skyguard-web\cron-favt
npx wrangler@latest login
npx wrangler@latest deploy
```

`login` откроет браузер для входа в Cloudflare. В выводе `deploy` должна быть строка расписания `*/5 * * * *`. Повторный `deploy` безопасен: он обновляет тот же Worker.

## Проверить

1. Подождите до 30 минут: расписание применяется до 15 минут, а события нового Worker могут появиться позже.
2. Откройте в Cloudflare: Workers & Pages → `skyobs-favt-cron` → Settings → Trigger Events → View events.
3. Запуски должны идти каждые 5 минут и быть успешными. Неудачный запуск означает, что проверка не состоялась.

Причину ошибки показывает `npx wrangler@latest tail skyobs-favt-cron`:

| Сообщение | Что делать |
|---|---|
| `favt: HTTP …` | Проверить, открывается ли сайт и `/api/v1/health` |
| `favt: channel @favt_info could not be read` | Telegram не ответил; если повторяется, проверить `https://t.me/s/favt_info` |
| `auto-poll: HTTP 403` | `HOOK_SECRET` здесь и в Pages не совпадает |
| `auto-poll: HTTP 503` | В Pages нет привязки `AGENT_DB` |

Успешный запуск подтверждает, что канал прочитан, но не доставку в Telegram. Для доставки в Pages должны быть заданы `AGENT_DB`, `BOT_TOKEN`, `HOOK_SECRET` и `BOT_USERNAME`.

## Опрос OAG (необязательно)

Чтобы Worker также опрашивал OAG, задайте `OAG_KEY` в Pages, затем выполните здесь `npx wrangler@latest secret put HOOK_SECRET` и введите то же значение, что в Pages. Это расходует квоту OAG. В этом режиме успешный запуск не подтверждает чтение `@favt_info`.

## Отключить

`npx wrangler@latest delete` удаляет Worker вместе с расписанием.
