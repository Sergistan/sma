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

    // Редактирование своего сообщения (только автор).
    UpdateMessageDto updateMessage(UpdateMessageDto updateMessageDto, String senderName);

    // Удаление своего сообщения (только автор).
    MessageDeleteIdRequest deleteMessage(MessageDeleteIdRequest messageDeleteIdRequest, String senderName);
}
