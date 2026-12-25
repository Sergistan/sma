-- Это нужно для правильной работы gen_random_uuid() в журнале изменений
CREATE EXTENSION IF NOT EXISTS "pgcrypto";
create table if not exists users
(
    id       bigserial primary key,
    name     varchar(255) not null unique,
    password varchar(255) not null,
    email    varchar(255) not null unique,
    role     varchar(256)
);
insert into users (id,name, password, email, role)
VALUES (1,'Sergey', '$2a$12$uhKy.MGqmfYcgbkTd3ZR.eyXKVrU3gm0epHhSy6cfXzydbX4n3Ws2', 'sergistan.utochkin@yandex.ru','ROLE_USER'); /* Пароль 111 */
insert into users (id, name, password, email, role)
VALUES (2, 'Ilya', '$2a$12$5lWa/FKZ925t3p.QDvj/oeo38ot7Lna9vhhiCYCOBv8YV0h2uN/5q', 'dzaga73i98@gmail.com', 'ROLE_USER'); /* Пароль 222 */
-- Последовательность users_id_seq осталась на 1 (id вставлены вручную), и
-- любая следующая IDENTITY-вставка получила бы уже занятый id=1. Сдвигаем
-- последовательность за последний вставленный id.
select setval('users_id_seq', 2, true);
create table if not exists followers
(
    user_id     bigint references users (id),
    follower_id bigint references users (id),
    primary key (user_id, follower_id)
);
-- Ilya подписан на Sergey: рассылка письма в интеграционном тесте
-- доходит до адресата.
insert into followers (user_id, follower_id) VALUES (1, 2);
-- Join-таблицы из User.friends / User.friendRequests. В ddl-auto: validate
-- Hibernate сверяет их с entity: финальный вид повторяет схему после
-- liquibase-миграций producer'а (alter_join_tables привёл int-колонки к
-- bigint под bigint PK users).
create table if not exists friends
(
    user_id   bigint references users (id),
    friend_id bigint references users (id),
    primary key (user_id, friend_id)
);
create table if not exists friend_requests
(
    user_id          bigint references users (id),
    friend_request_id bigint references users (id),
    primary key (user_id, friend_request_id)
);
create table if not exists chats
(
    id           bigserial primary key,
    created_at   timestamp,
    last_message varchar(255)
);
-- Таблица users_chats (состав чата: строки участия со статусом ACTIVE/LEFT)
-- в consumer не создаётся намеренно: ни одна его entity эту таблицу не
-- маппит — состав чата ведёт producer (см. producer/models/ChatParticipant).
-- ddl-auto: validate проверяет только отображённые сущностями таблицы, поэтому
-- её отсутствие валидацию не затрагивает.
-- Если в consumer появится ChatParticipant, таблица добавляется по образцу
-- producer'а: producer/src/main/resources/db/changelog/tables/users_chats.sql
-- + alter_users_chats.sql (колонки status/left_at, FK chats_id с
-- ON DELETE CASCADE).
create table if not exists messages
(
    id        bigserial primary key,
    sent_at   timestamp,
    text      varchar(255) not null,
    sender_id bigserial    references users (id) on delete set null,
    chat_id   bigserial    references chats (id) on delete set null
);

-- Строки доставки уведомлений: по одной на пару (событие, подписчик).
-- PENDING — письмо ещё не ушло (в очереди повторной доставки),
-- SENT — доставлено. Ключ составной: повторная доставка того же события
-- тому же адресату не создаёт второй строки.
create table if not exists notification_deliveries
(
    event_id   varchar(64)  not null,
    recipient  varchar(255) not null,
    status     varchar(16)  not null default 'PENDING',
    created_at timestamp    not null default now(),
    sent_at    timestamp,
    primary key (event_id, recipient)
);
