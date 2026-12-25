package com.utochkin.kafkaproducerforsma.exceptions;

/**
 * Неверное имя или пароль при логине. Маппится в HTTP 400: клиент прислал
 * данные, по которым аутентификация не прошла.
 */
public class InvalidCredentialsException extends RuntimeException {
    // Текст ошибки одинаков для несуществующего пользователя и неверного пароля:
    // различать их нельзя, иначе логин превращается в перебор имён.
    public InvalidCredentialsException() {
        super("Неверное имя пользователя и/или пароль");
    }
}
