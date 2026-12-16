-- Статус участия в чате: ACTIVE — пользователь в чате, LEFT — вышел из чата,
-- но сохраняет право вернуться в этот же чат.
--
-- Строка связи при выходе НЕ удаляется: по ней находится чат пары
-- (ChatRepository.findCommonChat), поэтому правило «между двумя
-- пользователями не более одного чата» не ломается повторным созданием
-- чата для той же пары. Существующие связи — участники чатов.
alter table users_chats add column status varchar(20) not null default 'ACTIVE';

-- Когда участник вышел из чата; null, пока он в чате.
alter table users_chats add column left_at timestamp;

-- Удаление чата удаляет и его связи с участниками: чат не остаётся
-- «осиротевшим», а освободившаяся пара может создать новый чат.
alter table users_chats drop constraint if exists users_chats_chats_id_fkey;
alter table users_chats add constraint users_chats_chats_id_fkey
    foreign key (chats_id) references chats (id) on delete cascade;
