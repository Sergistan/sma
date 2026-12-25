package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.request.CreateChatRequest;
import com.utochkin.kafkaproducerforsma.dto.response.ChatResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MyChatResponse;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Контракт сервиса чатов: создание, участие, история сообщений.
 * <p>
 * Правило чатов: между двумя пользователями не более одного чата. Поэтому
 * выход из чата не удаляет связь, а помечает её статусом LEFT: вернуться в
 * чат может только тот, кто его покинул, а посторонний в чат не вступает.
 */
public interface ChatService {
    // Выход текущего пользователя из чата. Чат остаётся в базе: у него есть
    // второй участник, а вышедший может вернуться.
    Long leaveChat(Long chatId);

    // Возврат текущего пользователя в чат, из которого он вышел.
    // Посторонний в чат не вступает.
    Long joinChat(Long chatId);

    // Создание чата между двумя друзьями. Если у пары уже есть чат, второй не
    // создаётся: вышедший из чата пользователь возвращается в существующий.
    ChatResponse createChat(CreateChatRequest request);

    // Чат по id (только для активных участников).
    ChatResponse getChatById(Long chatId);

    // Удаление чата по id (только участниками). Вызывается как напрямую
    // из ChatController, так и из FriendDeletedEventListener при удалении друга.
    void deleteChatById(Long chatId);

    // Последнее сообщение чата (только для участников).
    String getLastMessage (Long chatId);

    // Все чаты (только ADMIN), постранично.
    List<ChatResponse> getAllChats(Pageable pageable);

    // Чаты текущего пользователя, постранично: и активные, и те, из которых
    // он вышел (чтобы найти id чата и вернуться в него).
    List<MyChatResponse> getMyChats(Pageable pageable);

    // История сообщений чата (только для участников), постранично.
    List<MessageResponse> getAllMessagesInChat(Long chatId, Pageable pageable);

    // Участник ли пользователь с таким именем чата — проверка
    // WebSocket-подписки SUBSCRIBE /chat/{chatId}.
    boolean isChatMember(Long chatId, String username);
}
