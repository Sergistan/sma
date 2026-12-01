-- Дедупликация Kafka-событий на стороне consumer: eventId уже обработан —
-- письмо подписчикам повторно не отправляется (Kafka даёт at-least-once,
-- повторы доставки возможны при ребалансе и ретраях).
create table if not exists processed_messages
(
    event_id     varchar(64) primary key,
    processed_at timestamp not null default now()
);
