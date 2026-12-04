package com.utochkin.kafkaproducerforsma.exceptions;

/** Пользователь не найден; маппится в HTTP 404. */
public class UserNotFoundException extends RuntimeException{
    public UserNotFoundException() {
        super("Ошибка: пользователь не найден!");
    }
}