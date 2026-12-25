package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Пользователь не найден. Маппится в HTTP 404: клиент ссылается на
 * несуществующего пользователя.
 */
public class UserNotFoundException extends RuntimeException{
    // Текст ошибки одинаков для всех случаев: клиенту важно, что пользователя нет,
    // детали поиска в сообщении не нужны.
    public UserNotFoundException() {
        super("Ошибка: пользователь не найден!");
    }
}