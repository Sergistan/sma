-- need this for gen_random_uuid() in changelog work properly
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
VALUES (1,'Sergey', '$2a$12$uhKy.MGqmfYcgbkTd3ZR.eyXKVrU3gm0epHhSy6cfXzydbX4n3Ws2', 'sergistan.utochkin@yandex.ru','ROLE_USER'); /* password 111 */
insert into users (id, name, password, email, role)
VALUES (2, 'Ilya', '$2a$12$5lWa/FKZ925t3p.QDvj/oeo38ot7Lna9vhhiCYCOBv8YV0h2uN/5q', 'dzaga73i98@gmail.com', 'ROLE_USER'); /* password 222 */
create table if not exists followers
(
    user_id     int references users (id),
    follower_id int references users (id),
    primary key (user_id, follower_id)
);
-- Ilya подписан на Sergey: рассылка письма в интеграционном тесте
-- доходит до адресата.
insert into followers (user_id, follower_id) VALUES (1, 2);
create table if not exists chats
(
    id           bigserial primary key,
    created_at   timestamp,
    last_message varchar(255) not null
);
create table if not exists messages
(
    id        bigserial primary key,
    sent_at   timestamp,
    text      varchar(255) not null,
    sender_id bigserial    references users (id) on delete set null,
    chat_id   bigserial    references chats (id) on delete set null
);

-- Дедупликация Kafka-событий: eventId уже обработан - повторная доставка
-- не превращается в второе письмо (at-least-once).
create table if not exists processed_messages
(
    event_id     varchar(64) primary key,
    processed_at timestamp not null default now()
);
