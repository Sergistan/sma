-- Таблица outbox: события, подлежащие отправке в Kafka, пишутся В ТОЙ ЖЕ
-- транзакции, что и бизнес-данные (пост). Релей (KafkaOutboxRelay) забирает
-- их после коммита и шлёт в брокер. Гарантия at-least-once: событие не
-- теряется, даже если приложение упало сразу после коммита.
create table if not exists outbox_messages
(
    id          bigserial primary key,
    event_id    varchar(64)  not null unique,
    topic       varchar(255) not null,
    message_key bigint       not null,
    payload     text         not null,
    created_at  timestamp    not null default now(),
    sent_at     timestamp
);

-- Частичный индекс: релей сканирует только неотправленные записи.
create index if not exists idx_outbox_unsent on outbox_messages (id) where sent_at is null;
