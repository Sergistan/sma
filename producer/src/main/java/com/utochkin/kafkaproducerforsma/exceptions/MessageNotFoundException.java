package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Сообщение не найдено. Маппится в HTTP 404: клиент ссылается на сообщение,
 * которого в чате уже нет.
 */
public class MessageNotFoundException extends RuntimeException{
    // Текст ошибки одинаков для всех случаев: клиенту важно, что сообщения нет,
    // детали поиска в сообщении не нужны.
    public MessageNotFoundException() {
        super("Ошибка: сообщение не найдено!");
    }
}