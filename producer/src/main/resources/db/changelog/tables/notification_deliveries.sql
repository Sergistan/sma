-- Доставка уведомлений о посте по подписчикам: строка на пару
-- (событие, подписчик). Статус PENDING — «письмо ещё не ушло», SENT —
-- «доставлено». Строки PENDING и есть очередь повторной доставки:
-- Kafka-ретрай подхватывает только их, поэтому упавшее письмо не теряется,
-- а уже доставленное не дублируется.
--
-- Схема заменяет прежний маркер «событие обработано» (processed_messages):
-- тот помечал событие ДО отправки писем, и сбой SMTP или падение процесса
-- между отметкой и отправкой приводили к безвозвратной потере письма.
create table if not exists notification_deliveries
(
    event_id   varchar(64)  not null,
    recipient  varchar(255) not null,
    status     varchar(16)  not null default 'PENDING',
    created_at timestamp    not null default now(),
    sent_at    timestamp,
    primary key (event_id, recipient)
);

-- Индекс для уборки: удаляются доставленные строки (SENT) старше недели,
-- искать их по created_at дешевле, чем сканировать таблицу целиком.
create index if not exists idx_notification_deliveries_created_at
    on notification_deliveries (created_at);

-- Старый маркер дедупликации больше не используется: его роль (пометить
-- событие как обработанное) теперь выполняют строки notification_deliveries.
-- Данные — только маркеры, терять нечего.
drop table if exists processed_messages;
