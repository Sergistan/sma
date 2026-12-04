package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.ChatDto;
import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Контракт сервиса чатов: создание, участие, история сообщений.
 */
public interface ChatService {
    // Выход текущего пользователя из чата.
    Long leaveChat(Long chatId);

    // Вступление текущего пользователя в чат (только к другу).
    Long joinChat(Long chatId);

    // Создание чата между двумя друзьями.
    ChatDto createChat(ChatDto chatDto);

    // Чат по id (только для участников).
    ChatDto getChatById(Long chatId);

    // Удаление чата по id (только участниками).
    void deleteChatById(Long chatId);

    // Последнее сообщение чата (только для участников).
    String getLastMessage (Long chatId);

    // Все чаты (только ADMIN), постранично.
    List<ChatDto> getAllChats(Pageable pageable);

    // История сообщений чата (только для участников).
    List<MessageDto> getAllMessagesInChat(Long chatId);

    // Чат по id без проверки доступа — для внутреннего WebSocket-пути.
    ChatDto getChatByIdUnchecked(Long chatId);

    // Последнее сообщение без проверки доступа — для внутреннего пути.
    String getLastMessageUnchecked(Long chatId);

    // Участник ли пользователь с таким именем чата — проверка
    // WebSocket-подписки SUBSCRIBE /chat/{chatId}.
    boolean isChatMember(Long chatId, String username);
}
