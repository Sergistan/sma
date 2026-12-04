package com.utochkin.kafkaproducerforsma.exceptions;

/** Сообщение не найдено; маппится в HTTP 404. */
public class MessageNotFoundException extends RuntimeException{
    public MessageNotFoundException() {
        super("Ошибка: сообщение не найдено!");
    }
}