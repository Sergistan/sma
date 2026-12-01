package com.utochkin.kafkaproducerforsma.events;

/**
 * Событие «пользователь удалил друга».
 * UserServiceImpl публикует его вместо прямого вызова ChatService —
 * так развязывается циклическая зависимость UserService -> ChatService -> UserService.
 * Несёт id общего чата, который нужно удалить вместе с историей сообщений.
 */
public record FriendDeletedEvent(Long chatId) {
}
