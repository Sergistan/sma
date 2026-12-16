package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.request.DeleteMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.SendMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.request.UpdateMessageRequest;
import com.utochkin.kafkaproducerforsma.dto.response.DeleteMessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.MessageResponse;
import com.utochkin.kafkaproducerforsma.dto.response.UpdateMessageResponse;

/**
 * Контракт сервиса сообщений чата. Отправитель всегда передаётся параметром
 * (имя из JWT), а не берётся из тела сообщения.
 */
public interface MessageService {

    // Добавление сообщения в чат; чат и участник проверяются внутри.
    MessageResponse addMessage(Long chatId, SendMessageRequest request, String senderName);

    // Редактирование своего сообщения (только автор и только в чате
    // сообщения: chatId берётся из пути назначения, а не из тела фрейма).
    UpdateMessageResponse updateMessage(Long chatId, UpdateMessageRequest request, String senderName);

    // Удаление своего сообщения (только автор и только в чате сообщения:
    // chatId берётся из пути назначения, а не из тела фрейма).
    DeleteMessageResponse deleteMessage(Long chatId, DeleteMessageRequest request, String senderName);
}
