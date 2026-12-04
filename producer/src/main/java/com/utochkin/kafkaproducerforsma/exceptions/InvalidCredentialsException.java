package com.utochkin.kafkaproducerforsma.exceptions;

/** Неверное имя или пароль при логине; маппится в HTTP 400. */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("Неверное имя пользователя и/или пароль");
    }
}
