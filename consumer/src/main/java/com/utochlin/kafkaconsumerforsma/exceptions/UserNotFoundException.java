package com.utochlin.kafkaconsumerforsma.exceptions;

/** Автор события не найден в БД consumer'а; HTTP-ответов нет — пишется в лог/DLT. */
public class UserNotFoundException extends RuntimeException{
    public UserNotFoundException() {
        super("Ошибка: пользователь не найден!");
    }
}