package com.utochkin.kafkaproducerforsma.exceptions;

/** Пользователь не найден; маппится в HTTP 404. */
public class UserNotFoundException extends RuntimeException{
    public UserNotFoundException() {
        super("Error: user not found!");
    }
}