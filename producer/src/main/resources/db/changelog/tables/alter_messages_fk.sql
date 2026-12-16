-- Единственный источник правды для удаления сообщений чата — БД:
-- чат удалён (deleteChatById, leaveChat последним участником,
-- FriendDeletedEventListener) -> БД каскадно удаляет его сообщения.
-- Раньше был конфликт: JPA-каскад (CascadeType.REMOVE на
-- Chat.messages) удалял сообщения, а схема обещала оставить сирот
-- (on delete set null). Сироты были недоступны для чтения и копились
-- мусором. Каскады из моделей убраны, поведение закреплено в БД.
-- sender_id остаётся on delete set null: пользователя можно удалить,
-- не потеряв историю чата (автор сбрасывается в null).
alter table messages drop constraint if exists messages_chat_id_fkey;
alter table messages add constraint messages_chat_id_fkey
    foreign key (chat_id) references chats (id) on delete cascade;
