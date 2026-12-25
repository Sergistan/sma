package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Чат не найден. Маппится в HTTP 404: клиент ссылается на несуществующий
 * или уже удалённый чат, повторять тот же запрос бессмысленно.
 */
public class ChatNotFoundException extends RuntimeException{
    // Текст ошибки одинаков для всех случаев: клиенту важно, что чата нет,
    // детали поиска в сообщении не нужны.
    public ChatNotFoundException() {
        super("Ошибка: чат не найден!");
    }
}