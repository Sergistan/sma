package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Пост не найден. Маппится в HTTP 404: клиент ссылается на несуществующий
 * или уже удалённый пост.
 */
public class PostNotFoundException extends RuntimeException{
    // Текст ошибки одинаков для всех случаев: клиенту важно, что поста нет,
    // детали поиска в сообщении не нужны.
    public PostNotFoundException() {
        super("Ошибка: пост не найден!");
    }
}