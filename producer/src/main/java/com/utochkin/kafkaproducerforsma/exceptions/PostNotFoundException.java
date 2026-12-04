package com.utochkin.kafkaproducerforsma.exceptions;

/** Пост не найден; маппится в HTTP 404. */
public class PostNotFoundException extends RuntimeException{
    public PostNotFoundException() {
        super("Ошибка: пост не найден!");
    }
}