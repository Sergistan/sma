-- FK-колонки не должны сами генерировать значения: убираем дефолты bigserial.
alter table posts alter column user_id drop default;
alter table messages alter column sender_id drop default;
alter table messages alter column chat_id drop default;

-- Осиротевшие последовательности, созданные bigserial вместе с дефолтом.
drop sequence if exists posts_user_id_seq;
drop sequence if exists messages_sender_id_seq;
drop sequence if exists messages_chat_id_seq;

-- Роль обязательна: nullable-роль приводил бы к NPE в JwtEntity.getAuthorities().
alter table users alter column role set not null;

-- users_chats: приводим int к bigint — FK ссылается на bigint PK пользователей и чатов.
alter table users_chats alter column user_id type bigint;
alter table users_chats alter column chats_id type bigint;

-- Индексы на FK: выборки «сообщения чата» и «чаты пользователя» без полного скана.
create index if not exists idx_posts_user_id on posts (user_id);
create index if not exists idx_messages_chat_id on messages (chat_id);
create index if not exists idx_messages_sender_id on messages (sender_id);
create index if not exists idx_users_chats_user_id on users_chats (user_id);
create index if not exists idx_users_chats_chat_id on users_chats (chats_id);
create index if not exists idx_followers_user_id on followers (user_id);
create index if not exists idx_friends_user_id on friends (user_id);
