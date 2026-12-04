package com.utochkin.kafkaproducerforsma.services.interfaces;


import com.utochkin.kafkaproducerforsma.dto.MessageDto;
import com.utochkin.kafkaproducerforsma.dto.UpdateMessageDto;
import com.utochkin.kafkaproducerforsma.dto.request.MessageDeleteIdRequest;

/**
 * Контракт сервиса сообщений чата. Отправитель всегда передаётся параметром
 * (имя из JWT), а не берётся из тела сообщения.
 */
public interface MessageService {

    // Добавление сообщения в чат; чат и участник проверяются внутри.
    MessageDto addMessage(Long chatId, MessageDto messageDto, String senderName);

    // Редактирование своего сообщения (только автор и только в чате
    // сообщения: chatId берётся из пути назначения, а не из тела фрейма).
    UpdateMessageDto updateMessage(Long chatId, UpdateMessageDto updateMessageDto, String senderName);

    // Удаление своего сообщения (только автор и только в чате сообщения:
    // chatId берётся из пути назначения, а не из тела фрейма).
    MessageDeleteIdRequest deleteMessage(Long chatId, MessageDeleteIdRequest messageDeleteIdRequest, String senderName);
}
