-- FK-колонки join-таблиц связей пользователей остались int, хотя PK
-- users.id — bigint. PostgreSQL такой FK допускает, но типы должны
-- совпадать со схемой сущностей (Long): приводим к bigint, как в users_chats.
alter table friends alter column user_id type bigint;
alter table friends alter column friend_id type bigint;
alter table friend_requests alter column user_id type bigint;
alter table friend_requests alter column friend_request_id type bigint;
alter table followers alter column user_id type bigint;
alter table followers alter column follower_id type bigint;

-- Избыточные индексы: составной PK уже обслуживает запросы по левому
-- префиксу (users_chats — PK (chats_id, user_id); friends — PK (user_id,
-- friend_id); followers — PK (user_id, follower_id)).
drop index if exists idx_users_chats_chat_id;
drop index if exists idx_friends_user_id;
drop index if exists idx_followers_user_id;
