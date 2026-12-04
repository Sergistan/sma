-- Фикстура PostServiceCachingTest: пост без картинки (колонки image_link
-- больше нет — presigned-ссылка генерируется при выдаче).
insert into posts (id, description, message, image_name, created_at, user_id)
values (1111, 'Description test', 'Message test', null, '2024-03-11 10:23:54', 1);
