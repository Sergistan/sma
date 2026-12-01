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
    MessageDto addMessage(Long chatId, MessageDto messageDTO, String senderName);

    // Редактирование своего сообщения (только автор).
    UpdateMessageDto update(UpdateMessageDto updateMessageDto, String senderName);

    // Удаление своего сообщения (только автор).
    MessageDeleteIdRequest deleteById(MessageDeleteIdRequest messageDeleteIdRequest, String senderName);
}
