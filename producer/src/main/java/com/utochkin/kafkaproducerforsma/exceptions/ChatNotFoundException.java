package com.utochkin.kafkaproducerforsma.exceptions;

/** Чат не найден; маппится в HTTP 404. */
public class ChatNotFoundException extends RuntimeException{
    public ChatNotFoundException() {
        super("Ошибка: чат не найден!");
    }
}