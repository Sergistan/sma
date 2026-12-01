package com.utochkin.kafkaproducerforsma.exceptions;

/** Неверное имя или пароль при логине; маппится в HTTP 400. */
public class InvalidCredentialsException extends RuntimeException {
    public InvalidCredentialsException() {
        super("Incorrect username and/or password");
    }
}
